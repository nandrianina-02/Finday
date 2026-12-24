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
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Actions
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.Mouvement
import com.finday.app.core.ui.PermissionRequest
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.rememberPermissionState
import com.finday.app.core.util.Operator
import com.finday.app.core.util.Operators
import com.finday.app.data.recharge.CardColors
import com.finday.app.core.db.RechargeJournal
import com.finday.app.data.recharge.CardReader
import com.finday.app.data.recharge.OffreYas
import com.finday.app.core.log.Journal
import com.finday.app.data.recharge.IssueRecharge
import com.finday.app.data.recharge.RechargeCode
import com.finday.app.data.recharge.ScanTimer
import com.finday.app.data.recharge.StableReading
import com.finday.app.data.recharge.TypeRecharge
import com.finday.app.data.recharge.UsageAirtel
import com.finday.app.data.recharge.Zone
import com.finday.app.data.sim.Sim
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Zone lue, en fractions de l'aperçu : une bande horizontale, là où se trouve le code gratté. */
private const val CADRE_GAUCHE = 0.07f
private const val CADRE_LARGEUR = 0.86f
private const val CADRE_HAUT = 0.36f
private const val CADRE_HAUTEUR = 0.14f

/** Écart minimal entre deux images lues : la lecture suit la caméra sans chauffer le téléphone. */
private const val INTERVALLE_MS = 100L

/** Recharges gardées dans l'historique : les plus anciennes sont effacées au-delà. */
private const val HISTORIQUE_MAX = 200

/** Durée d'affichage du code lu avant l'envoi automatique : le temps de le lire des yeux, pas plus. */
private const val DELAI_VERIF_MS = 1200L

private sealed interface Etat {
    data object Lecture : Etat
    data class Verif(val code: String, val operateur: Operator) : Etat
    data class Choix(val code: String) : Etat
    data class Envoi(val code: String, val operateur: Operator?) : Etat
    /** [operateur] : Yas propose ensuite ses offres, achetées avec le crédit entré. */
    data class Reponse(val code: String, val texte: String, val operateur: Operator? = null) : Etat
}

/**
 * Recharge par carte à gratter : la caméra lit le code dans le cadre, puis
 * Finday compose la demande de recharge de l'opérateur, en arrière-plan.
 *
 * Le code retenu est celui du cadre, et de la longueur propre à l'opérateur :
 * le numéro de série de la carte n'a jamais cette longueur. Comme l'envoi part
 * sans confirmation (choix de l'utilisateur), le code doit être lu deux fois à
 * l'identique. Airtel fait exception : la même carte recharge le crédit, les
 * appels ou Internet, la personne choisit. Le code n'est ni enregistré ni
 * journalisé (CDC 17).
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    // Offre Yas en cours d'achat après la recharge, et réponse de Yas.
    var offreEnCours by remember { mutableStateOf<OffreYas?>(null) }
    var reponseOffre by remember { mutableStateOf<String?>(null) }
    val tailleVue = remember { AtomicReference(Size.Zero) }
    val analyse = remember { AtomicBoolean(true) }

    // Lecteur et fil créés dès l'ouverture : le modèle se charge pendant que la carte est
    // placée, pas à la première image.
    val lecteur = remember { CardReader() }
    val executeur = remember { Executors.newSingleThreadExecutor() }
    val stable = remember { StableReading(2) }
    val chrono = remember { AtomicReference(ScanTimer()) }
    val liaison = remember { AtomicReference<Pair<ProcessCameraProvider, Array<UseCase>>?>(null) }
    LaunchedEffect(camera.granted) {
        if (camera.granted) executeur.execute { lecteur.prechauffer() }
    }

    /** Nouvelle lecture : l'écran redevient prêt, sans reste de la carte précédente. */
    fun reprendre() {
        etat = Etat.Lecture
        offreEnCours = null
        reponseOffre = null
        chrono.set(ScanTimer())
        stable.reset()
        analyse.set(true)
    }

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

    /**
     * Historique des recharges : opérateur, type, date et issue. Ni le code de la carte
     * ni le texte de la réponse USSD (CDC 17, comme au clavier) : la réponse s'affiche
     * à l'écran puis s'oublie, seule son issue ([IssueRecharge]) est gardée. Écrit dans
     * la portée de l'application : une réponse qui arrive après la fermeture de
     * l'écran est quand même notée.
     */
    fun noter(op: Operator, type: TypeRecharge, reponse: String?, offre: String = "") {
        val ligne = RechargeJournal(
            operateur = op.name,
            type = type.name,
            offre = offre,
            date = System.currentTimeMillis(),
            reponse = IssueRecharge.classer(reponse),
        )
        c.scope.launch {
            runCatching {
                c.db.recharges().inserer(ligne)
                c.db.recharges().elaguer(HISTORIQUE_MAX)
            }
        }
    }

    /**
     * [choisi] : format imposé par un choix (Airtel : appels ou Internet) ou tout juste saisi,
     * sinon celui des réglages. [type] : ce que la recharge apporte, pour l'historique.
     */
    fun envoyer(code: String, op: Operator, choisi: String? = null, type: TypeRecharge = TypeRecharge.CREDIT) {
        val modele = choisi ?: format(op)
        if (!RechargeCode.isValidTemplate(modele)) {
            formatPour = code to op
            return
        }
        if (!appel.granted) {
            appel.request()
            // L'analyse s'est arrêtée sur la carte lue : sans reprise, l'écran revenait à la
            // consigne mais ne lisait plus rien. Le choix Airtel, lui, reste affiché pour être refait.
            if (etat !is Etat.Choix) reprendre()
            return
        }
        val sim = simPour(op)
        val ussd = RechargeCode.ussd(modele, code)
        if (!RechargeCode.isUssd(modele)) {
            // Recharge par appel (Orange : 202 suivi du code) : l'appel part tout seul.
            haptics.confirm()
            Actions.placeCall(context, ussd, sim?.account)
            etat = Etat.Reponse(code, context.getString(R.string.recharge_call_started), op)
            noter(op, type, null)
            return
        }
        etat = Etat.Envoi(code, op)
        // Pas de réponse lisible : la session d'Android affiche la réponse elle-même.
        val repli = {
            Actions.placeCall(context, ussd, sim?.account)
            etat = Etat.Reponse(code, context.getString(R.string.recharge_opened_menu), op)
            noter(op, type, null)
        }
        val base = context.getSystemService(TelephonyManager::class.java)
        val tm = if (sim != null) base?.createForSubscriptionId(sim.subscriptionId) else base
        if (tm == null) {
            repli()
            return
        }
        runCatching {
            tm.sendUssdRequest(
                ussd,
                object : TelephonyManager.UssdResponseCallback() {
                    override fun onReceiveUssdResponse(t: TelephonyManager, request: String, response: CharSequence) {
                        haptics.confirm()
                        etat = Etat.Reponse(code, response.toString(), op)
                        noter(op, type, response.toString())
                    }

                    override fun onReceiveUssdResponseFailed(t: TelephonyManager, request: String, failureCode: Int) {
                        repli()
                    }
                },
                Handler(Looper.getMainLooper()),
            )
        }.onFailure { repli() }
    }

    /**
     * Offre Yas achetée avec le crédit qui vient d'entrer. Une offre à valider (« 1 »)
     * ouvre la fenêtre USSD d'Android, seule à pouvoir répondre au menu ; les autres
     * partent directement et la réponse de Yas s'affiche ici.
     */
    fun acheterOffre(offre: OffreYas) {
        if (!appel.granted) {
            appel.request()
            return
        }
        haptics.tap()
        val sim = simPour(Operator.YAS)
        val repli = {
            Actions.placeCall(context, offre.ussd, sim?.account)
            offreEnCours = null
            reponseOffre = if (offre.aValider) {
                context.getString(R.string.recharge_offre_valider, offre.nom)
            } else {
                context.getString(R.string.recharge_opened_menu)
            }
            noter(Operator.YAS, TypeRecharge.OFFRE, null, offre.nom)
        }
        val base = context.getSystemService(TelephonyManager::class.java)
        val tm = if (sim != null) base?.createForSubscriptionId(sim.subscriptionId) else base
        if (offre.aValider || tm == null) {
            repli()
            return
        }
        offreEnCours = offre
        reponseOffre = null
        runCatching {
            tm.sendUssdRequest(
                offre.ussd,
                object : TelephonyManager.UssdResponseCallback() {
                    override fun onReceiveUssdResponse(t: TelephonyManager, request: String, response: CharSequence) {
                        haptics.confirm()
                        offreEnCours = null
                        reponseOffre = response.toString()
                        noter(Operator.YAS, TypeRecharge.OFFRE, response.toString(), offre.nom)
                    }

                    override fun onReceiveUssdResponseFailed(t: TelephonyManager, request: String, failureCode: Int) {
                        repli()
                    }
                },
                Handler(Looper.getMainLooper()),
            )
        }.onFailure { repli() }
    }

    fun codeLu(code: String, marque: Operator?) {
        haptics.confirm()
        val op = marque ?: operateurDe(simPour(null))
        // Le code s'affiche un instant avant l'envoi automatique ; quitter l'écran l'annule.
        // La carte Airtel sert à trois recharges : rien ne part avant le choix.
        etat = when (op) {
            null -> {
                choixOperateur = code
                Etat.Lecture
            }
            Operator.AIRTEL -> Etat.Choix(code)
            else -> Etat.Verif(code, op)
        }
    }

    /** Recharge Airtel choisie : le crédit suit le format des réglages, appels et Internet celui de la carte. */
    fun envoyerAirtel(code: String, usage: UsageAirtel) {
        haptics.tap()
        Journal.event("scan_recharge", chrono.get().resume(0))
        val type = when (usage) {
            UsageAirtel.CREDIT -> TypeRecharge.CREDIT
            UsageAirtel.APPELS -> TypeRecharge.APPELS
            UsageAirtel.INTERNET -> TypeRecharge.INTERNET
        }
        envoyer(code, Operator.AIRTEL, if (usage == UsageAirtel.CREDIT) null else usage.modele, type)
    }

    // Même charpente que les autres écrans : barre du haut sur le cadre, feuille arrondie
    // portant l'aperçu de la caméra puis, sous un filet, le panneau de l'étape en cours.
    Scaffold(
        containerColor = FindayTheme.colors.frame,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.recharge_title), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                },
                actions = {
                    IconButton(onClick = {
                        haptics.tap()
                        nav.historiqueRecharges()
                    }) {
                        Icon(Icons.Rounded.History, stringResource(R.string.recharge_historique_titre))
                    }
                    if (camera.granted) {
                        IconButton(onClick = {
                            lampe = !lampe
                            haptics.tap()
                            cameraActive?.cameraControl?.enableTorch(lampe)
                        }) {
                            Icon(
                                if (lampe) Icons.Rounded.FlashlightOff else Icons.Rounded.FlashlightOn,
                                stringResource(R.string.recharge_torch),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
    ) { marges ->
    SheetBox(Modifier.padding(marges).padding(bottom = 6.dp).fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxWidth().weight(1f).background(FindayTheme.colors.photoBackdrop)) {
        when {
            !camera.granted -> Box(Modifier.fillMaxSize().background(FindayTheme.colors.sheet)) {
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
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            // TextureView plutôt que SurfaceView : seule elle suit l'arrondi de la feuille.
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        }
                    },
                    update = { vue ->
                        if (vue.tag == null) {
                            vue.tag = true
                            val fournisseur = ProcessCameraProvider.getInstance(context)
                            fournisseur.addListener({
                                val p = runCatching { fournisseur.get() }.getOrNull() ?: return@addListener
                                val apercu = Preview.Builder().build().also { it.setSurfaceProvider(vue.surfaceProvider) }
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
                                        if (!analyse.get() || maintenant - dernier < INTERVALLE_MS) return@setAnalyzer
                                        dernier = maintenant
                                        val minuteur = chrono.get()
                                        minuteur.imageRecue()
                                        val droite = tourner(image.toBitmap(), image.imageInfo.rotationDegrees)
                                        val cadre = cadreDansImage(droite, tailleVue.get()) ?: return@setAnalyzer
                                        val debutLecture = System.nanoTime()
                                        val lecture = lecteur.lire(droite)
                                        minuteur.lecture((System.nanoTime() - debutLecture) / 1_000_000)
                                        if (lecture == null) return@setAnalyzer
                                        // Une seule lecture sert à tout : l'opérateur (texte imprimé, sinon
                                        // couleur : la carte Yas ne porte aucun nom), qui fixe la longueur du
                                        // code, puis le code dans le cadre.
                                        val parTexte = RechargeCode.brandOf(lecture.texte)
                                        val parCouleur = couleurDe(droite)
                                        val marque = RechargeCode.marque(parTexte, parCouleur)
                                        val lu = RechargeCode.codeLu(lecture.lignes, cadre, marque)
                                        if (lu != null) minuteur.codeVu()
                                        // Lecteur hésitant sur la ligne du code : une lecture identique de plus.
                                        val code = stable.offer(lu?.code, RechargeCode.lecturesExigees(lu?.confiance ?: 1f))
                                        if (code != null && analyse.compareAndSet(true, false)) {
                                            minuteur.codeConfirme()
                                            val etape = when {
                                                marque == null -> "aucun"
                                                parTexte != null -> "texte"
                                                else -> "couleur"
                                            }
                                            minuteur.operateur(etape, 0)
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
                                    liaison.set(p to arrayOf<UseCase>(apercu, analyseur))
                                }
                            }, ContextCompat.getMainExecutor(context))
                        }
                    },
                )
                Viseur(lecture = etat == Etat.Lecture)
            }
        }
    }
        HorizontalDivider(thickness = 0.6.dp)

        // Panneau : consigne, puis code lu, choix et réponse de l'opérateur. Un fondu court
        // accompagne le passage d'une étape à l'autre, au lieu d'un changement d'un coup ;
        // à l'intérieur d'une étape (réponse d'une offre), rien ne rejoue.
        AnimatedContent(
            targetState = etat,
            contentKey = { it::class },
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(Mouvement.BREF)) },
            label = "etape_recharge",
            modifier = Modifier.fillMaxWidth(),
        ) { e ->
            Column(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                when (e) {
                    Etat.Lecture -> {
                        Text(stringResource(R.string.recharge_hint), style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.recharge_privacy),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is Etat.Verif -> {
                        CodeAffiche(e.code)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.recharge_verify, e.operateur.label),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    is Etat.Choix -> {
                        CodeAffiche(e.code)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.recharge_airtel_choix),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(4.dp))
                        UsageAirtel.entries.forEachIndexed { i, usage ->
                            if (i > 0) HorizontalDivider()
                            LigneUsage(usage) { envoyerAirtel(e.code, usage) }
                        }
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { reprendre() }) { Text(stringResource(R.string.common_cancel)) }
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
                        if (e.operateur == Operator.YAS) {
                            Spacer(Modifier.height(16.dp))
                            Text(
                                stringResource(R.string.recharge_offres_titre),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(4.dp))
                            OffreYas.entries.forEachIndexed { i, offre ->
                                if (i > 0) HorizontalDivider()
                                LigneOffre(offre, enCours = offreEnCours == offre, actif = offreEnCours == null) { acheterOffre(offre) }
                            }
                            reponseOffre?.let {
                                Spacer(Modifier.height(8.dp))
                                Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth())
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = {
                            haptics.tap()
                            reprendre()
                        }) { Text(stringResource(R.string.recharge_again)) }
                    }
                }
            }
        }
    }
    }
    }

    // Code affiché un instant, puis envoi automatique. Quitter l'écran annule la tâche : rien ne part.
    (etat as? Etat.Verif)?.let { v ->
        LaunchedEffect(v) {
            delay(DELAI_VERIF_MS)
            Journal.event("scan_recharge", chrono.get().resume(DELAI_VERIF_MS))
            envoyer(v.code, v.operateur)
            // Format ou autorisation manquants : un dialogue ou une demande s'est ouvert, la lecture reprend.
            if (etat is Etat.Verif) etat = Etat.Lecture
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { cameraActive?.cameraControl?.enableTorch(false) }
            analyse.set(false)
            // La caméra s'arrête avec l'écran : sinon l'analyse continuerait en arrière-plan.
            runCatching { liaison.get()?.let { (p, cas) -> p.unbind(*cas) } }
            // Le lecteur est fermé sur son fil, après la lecture en cours, jamais pendant.
            executeur.execute { lecteur.close() }
            executeur.shutdown()
        }
    }

    // Opérateur introuvable (carte sans marque lisible, SIM inconnue) : on le demande.
    choixOperateur?.let { code ->
        AlertDialog(
            onDismissRequest = { choixOperateur = null; reprendre() },
            title = { Text(stringResource(R.string.recharge_pick_operator)) },
            text = {
                Column {
                    listOf(Operator.YAS, Operator.ORANGE, Operator.AIRTEL).forEach { op ->
                        Text(
                            op.label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable {
                                choixOperateur = null
                                if (op == Operator.AIRTEL) etat = Etat.Choix(code) else envoyer(code, op)
                            }.padding(vertical = 14.dp),
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choixOperateur = null; reprendre() }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    // Premier usage pour un opérateur : son format de recharge, enregistré pour la suite.
    formatPour?.let { (code, op) ->
        var saisie by remember(op) { mutableStateOf(format(op).ifBlank { "" }) }
        val valide = RechargeCode.isValidTemplate(saisie)
        AlertDialog(
            onDismissRequest = { formatPour = null; reprendre() },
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
                        envoyer(code, op, saisie)
                    }
                }) { Text(stringResource(R.string.recharge_format_save)) }
            },
            dismissButton = { TextButton(onClick = { formatPour = null; reprendre() }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

/** Code lu, en groupes de quatre chiffres, grand et lisible. */
@Composable
private fun CodeAffiche(code: String) {
    Text(stringResource(R.string.recharge_found), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    Text(
        // Groupes de cinq pour un code Airtel (15 chiffres), comme imprimés sur la carte : la
        // comparaison des yeux est immédiate. Groupes de quatre sinon.
        code.chunked(if (code.length == 15) 5 else 4).joinToString(" "),
        style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum", letterSpacing = 1.sp),
        fontWeight = FontWeight.SemiBold,
    )
}

/** Masque sombre autour du cadre de lecture, avec un trait qui balaie lentement. */
@Composable
private fun Viseur(lecture: Boolean) {
    val t = rememberInfiniteTransition(label = "viseur")
    val p = t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "balayage")
    val accent = MaterialTheme.colorScheme.primary
    val surImage = FindayTheme.colors.onPhoto
    val voile = FindayTheme.colors.veil.copy(alpha = 0.55f)
    // Code trouvé : le cadre passe à la couleur d'accent en fondu court, en même temps
    // que la vibration de confirmation, au lieu de changer d'un coup.
    val couleurCadre by animateColorAsState(if (lecture) surImage else accent, tween(200), label = "cadre")
    Canvas(Modifier.fillMaxSize()) {
        val l = size.width * CADRE_GAUCHE
        val h = size.height * CADRE_HAUT
        val w = size.width * CADRE_LARGEUR
        val ht = size.height * CADRE_HAUTEUR
        drawRect(voile, Offset.Zero, Size(size.width, h))
        drawRect(voile, Offset(0f, h + ht), Size(size.width, size.height - h - ht))
        drawRect(voile, Offset(0f, h), Size(l, ht))
        drawRect(voile, Offset(l + w, h), Size(size.width - l - w, ht))
        drawRoundRect(
            color = couleurCadre,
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

/** Une recharge Airtel au choix : pictogramme, nom, et le code imprimé sur la carte pour la reconnaître. */
@Composable
private fun LigneUsage(usage: UsageAirtel, onClick: () -> Unit) {
    val (icone, nom) = when (usage) {
        UsageAirtel.CREDIT -> Icons.Rounded.AccountBalanceWallet to R.string.recharge_airtel_credit
        UsageAirtel.APPELS -> Icons.Rounded.Call to R.string.recharge_airtel_appels
        UsageAirtel.INTERNET -> Icons.Rounded.Language to R.string.recharge_airtel_internet
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icone, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(stringResource(nom), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(
            usage.modele.substringBefore("{code}"),
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Une offre Yas : nom, code composé (ou attente de la réponse), mention de la validation à taper. */
@Composable
private fun LigneOffre(offre: OffreYas, enCours: Boolean, actif: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = actif, onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.LocalOffer, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(offre.nom, style = MaterialTheme.typography.bodyLarge)
            if (offre.aValider) {
                Text(
                    stringResource(R.string.recharge_offre_a_valider),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (enCours) {
            FindayLoader(size = 20.dp)
        } else {
            Text(
                offre.ussd,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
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
 * Le cadre de visée reporté en pixels de l'image analysée. L'aperçu remplit
 * l'écran en rognant l'image (FILL_CENTER) : on applique le même calcul.
 */
private fun cadreDansImage(image: Bitmap, vue: Size): Zone? {
    if (vue.width <= 0f || vue.height <= 0f) return null
    val echelle = maxOf(vue.width / image.width, vue.height / image.height)
    val dx = (vue.width - image.width * echelle) / 2f
    val dy = (vue.height - image.height * echelle) / 2f
    val gauche = (vue.width * CADRE_GAUCHE - dx) / echelle
    val haut = (vue.height * CADRE_HAUT - dy) / echelle
    return Zone(
        gauche = gauche,
        haut = haut,
        droite = gauche + vue.width * CADRE_LARGEUR / echelle,
        bas = haut + vue.height * CADRE_HAUTEUR / echelle,
    )
}
