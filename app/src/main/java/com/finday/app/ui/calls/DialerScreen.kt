package com.finday.app.ui.calls

import androidx.compose.material.icons.rounded.DocumentScanner
import com.finday.app.core.util.Operators
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AssistChip
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.ui.rememberHaptics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import android.annotation.SuppressLint
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings as SystemSettings
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.system.Perms
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Actions
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.Mouvement
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SimPickerDialog
import com.finday.app.core.ui.rememberCallLauncher
import com.finday.app.core.ui.rememberPermissionState
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.UssdMenus
import com.finday.app.core.util.CodeComposeur
import com.finday.app.core.util.CodesComposeur
import com.finday.app.core.util.CurseurSaisie
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import com.finday.app.data.contacts.Contact
import com.finday.app.data.sim.Sim
import com.finday.app.ui.navigation.LocalNavigator
import com.finday.app.ui.contacts.avatarKey
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.Normalizer

private val touches = listOf(
    "1" to "", "2" to "ABC", "3" to "DEF",
    "4" to "GHI", "5" to "JKL", "6" to "MNO",
    "7" to "PQRS", "8" to "TUV", "9" to "WXYZ",
    "*" to "", "0" to "+", "#" to "",
)

/**
 * Codes mobile money des opérateurs malgaches (CDC 4) : ils ouvrent le menu
 * de l'opérateur, en session interactive gérée par Android. Aucun code secret
 * n'est saisi ni conservé par Finday.
 */
private val mobileMoney = listOf(
    "MVola" to "#111#",
    "Orange Money" to "#144#",
    "Airtel Money" to "*436#",
)

/**
 * Services mobile money des SIM présentes : MVola pour Telma (marque Yas),
 * Orange Money pour Orange, Airtel Money pour Airtel. Sans SIM reconnue,
 * les trois restent proposés.
 */
private fun mobileMoneyFor(sims: List<Sim>): List<Pair<String, String>> {
    val noms = sims.joinToString(" ") { (it.carrier + " " + it.label).lowercase() }
    val trouves = mobileMoney.filter { (service, _) ->
        when (service) {
            "MVola" -> "telma" in noms || "yas" in noms || "mvola" in noms
            "Orange Money" -> "orange" in noms
            else -> "airtel" in noms
        }
    }
    return trouves.ifEmpty { mobileMoney }
}

private sealed interface UssdState {
    data object Running : UssdState
    data class Response(val text: String) : UssdState
    data class Failure(val message: Int, val code: Int? = null) : UssdState
}

/**
 * Réponse USSD arrivée après la sortie du clavier : l'état de l'écran n'existe
 * plus et la réponse était perdue. Elle est gardée en mémoire seulement, jamais
 * écrite ni journalisée (CDC 17), et rendue à la prochaine ouverture du clavier
 * si elle est encore récente.
 */
private object ReponseUssdTardive {
    class Attente(val code: String, val sim: Sim?, val texte: String, val recueLe: Long)

    /** Au-delà, un solde ou un forfait affiché n'a plus de contexte : mieux vaut ne rien montrer. */
    private const val VALIDITE_MS = 5 * 60 * 1000L

    @Volatile private var attente: Attente? = null

    fun garder(code: String, sim: Sim?, texte: String) {
        attente = Attente(code, sim, texte, System.currentTimeMillis())
    }

    /** Rend la réponse une seule fois, puis l'oublie. */
    fun prendre(): Attente? {
        val a = attente ?: return null
        attente = null
        return a.takeIf { System.currentTimeMillis() - it.recueLe < VALIDITE_MS }
    }
}

internal data class Suggestion(val contact: Contact, val number: String)

/** Clavier téléphonique : lettre vers chiffre, pour la recherche T9. */
private fun t9(texte: String): String {
    val sansAccent = Normalizer.normalize(texte, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
    return buildString {
        sansAccent.forEach { c ->
            append(
                when (c) {
                    in 'a'..'c' -> '2'; in 'd'..'f' -> '3'; in 'g'..'i' -> '4'; in 'j'..'l' -> '5'
                    in 'm'..'o' -> '6'; in 'p'..'s' -> '7'; in 't'..'v' -> '8'; in 'w'..'z' -> '9'
                    in '0'..'9' -> c
                    else -> ' '
                },
            )
        }
    }
}

/** Contacts correspondant à la saisie, par numéro ou par nom tapé au clavier (CDC 4). */
internal fun suggestions(saisie: String, contacts: List<Contact>): List<Suggestion> {
    val chiffres = saisie.filter { it.isDigit() }
    if (chiffres.isEmpty()) return emptyList()
    val out = ArrayList<Suggestion>()
    // Un contact n'est proposé qu'une fois : la liste exige une clé unique par ligne.
    val vus = HashSet<Long>()
    for (c in contacts) {
        if (!vus.add(c.id)) continue
        val parNumero = c.phones.firstOrNull { it.number.filter(Char::isDigit).contains(chiffres) }
        if (parNumero != null) {
            out += Suggestion(c, parNumero.number)
        } else if (chiffres.length >= 2 && saisie.all { it.isDigit() }) {
            val code = t9(c.name)
            val ok = code.split(' ').any { it.startsWith(chiffres) } || code.replace(" ", "").startsWith(chiffres)
            val num = c.primaryNumber
            if (ok && num != null) out += Suggestion(c, num)
        }
        if (out.size >= 30) break
    }
    return out
}

private fun toneOf(c: Char): Int? = when (c) {
    in '0'..'9' -> ToneGenerator.TONE_DTMF_0 + (c - '0')
    '*' -> ToneGenerator.TONE_DTMF_S
    '#' -> ToneGenerator.TONE_DTMF_P
    else -> null
}

/** Une requête USSD à réponse unique ; les menus à étapes passent par le système. */
private fun isSingleShotUssd(code: String): Boolean =
    PhoneNumbers.isUssd(code) && code.length >= 2 && code[1].isDigit()

@SuppressLint("MissingPermission")
private fun sendUssd(context: android.content.Context, code: String, sim: Sim?, onResult: (UssdState) -> Unit) {
    val base = context.getSystemService(TelephonyManager::class.java)
    if (base == null) {
        onResult(UssdState.Failure(R.string.call_ussd_unavailable))
        return
    }
    val tm = if (sim != null) base.createForSubscriptionId(sim.subscriptionId) else base
    // La réponse n'est ni journalisée ni conservée (CDC 17) : elle ne vit que
    // dans l'état de l'écran, effacé à sa fermeture.
    runCatching {
        tm.sendUssdRequest(
            code,
            object : TelephonyManager.UssdResponseCallback() {
                override fun onReceiveUssdResponse(telephonyManager: TelephonyManager, request: String, response: CharSequence) {
                    onResult(UssdState.Response(response.toString()))
                }

                override fun onReceiveUssdResponseFailed(telephonyManager: TelephonyManager, request: String, failureCode: Int) {
                    onResult(
                        when (failureCode) {
                            TelephonyManager.USSD_ERROR_SERVICE_UNAVAIL -> UssdState.Failure(R.string.call_ussd_unavailable)
                            TelephonyManager.USSD_RETURN_FAILURE -> UssdState.Failure(R.string.call_ussd_failed)
                            else -> UssdState.Failure(R.string.call_ussd_error, failureCode)
                        },
                    )
                }
            },
            Handler(Looper.getMainLooper()),
        )
    }.onFailure { onResult(UssdState.Failure(R.string.call_ussd_unavailable)) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DialerScreen(number: String?) {
    val context = LocalContext.current
    val container = context.app
    val navigator = LocalNavigator.current
    val appeler = rememberCallLauncher()
    val haptic = rememberHaptics()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val settings by container.prefs.settings.collectAsStateWithLifecycle(Settings())
    val permAppel = rememberPermissionState(arrayOf(android.Manifest.permission.CALL_PHONE))

    var saisie by rememberSaveable { mutableStateOf(number?.let { PhoneNumbers.sanitizeDialString(it) }.orEmpty()) }
    // Curseur dans la saisie : null = en fin de saisie, il suit la frappe. Un toucher
    // sur le numéro le place pour corriger un chiffre au milieu.
    var curseur by rememberSaveable { mutableStateOf<Int?>(null) }
    fun position() = (curseur ?: saisie.length).coerceIn(0, saisie.length)
    fun inserer(texte: String) {
        val (nouvelle, p) = CurseurSaisie.inserer(saisie, position(), texte, MAX_SAISIE)
        saisie = nouvelle
        if (curseur != null) curseur = p
    }
    fun effacer() {
        val (nouvelle, p) = CurseurSaisie.effacer(saisie, position())
        saisie = nouvelle
        if (curseur != null) curseur = p
    }
    fun remplacer(texte: String) {
        saisie = texte
        curseur = null
    }
    var ussd by remember { mutableStateOf<UssdState?>(null) }
    var ussdCode by remember { mutableStateOf("") }
    var ussdSim by remember { mutableStateOf<Sim?>(null) }
    var choixSimUssd by remember { mutableStateOf<String?>(null) }
    // `*#06#` : identifiants lus (liste vide = Android refuse), null = fenêtre fermée.
    var identifiants by remember { mutableStateOf<List<Pair<Int, String>>?>(null) }

    val simsPresentes by container.sims.sims.collectAsStateWithLifecycle()
    // SIM de cet appel, visible et changeable d'un toucher en double SIM (CDC 9).
    var simChoisie by remember { mutableStateOf<Sim?>(null) }
    LaunchedEffect(simsPresentes, settings.callAccountId) {
        if (simChoisie == null || simChoisie !in simsPresentes) simChoisie = container.sims.byAccountId(settings.callAccountId)
    }
    val contacts by container.contacts.contacts.collectAsStateWithLifecycle()
    // Opérateur de la SIM qui servira à l'appel : choisie, sinon l'unique carte.
    val operateurSim = (simChoisie ?: simsPresentes.singleOrNull())?.let { it.carrier + " " + it.label }
    val propositions = remember(saisie, contacts) { suggestions(saisie, contacts.orEmpty()) }
    val recents by produceState(emptyList<com.finday.app.data.calls.CallEntry>()) {
        value = container.calls.recentNumbers(10).filter { !it.isHidden }
    }
    val exact = remember(saisie, contacts) { if (saisie.count(Char::isDigit) >= 7) container.contacts.index.value.find(saisie) else null }

    // Tonalités locales du clavier, si l'utilisateur les a activées dans Android.
    val tonalites = remember {
        val actives = SystemSettings.System.getInt(context.contentResolver, SystemSettings.System.DTMF_TONE_WHEN_DIALING, 1) == 1
        if (actives) runCatching { ToneGenerator(AudioManager.STREAM_DTMF, 70) }.getOrNull() else null
    }
    DisposableEffect(Unit) { onDispose { tonalites?.release() } }

    // Clavier encore affiché ? Une réponse USSD arrivée après sa fermeture est
    // gardée pour la prochaine ouverture au lieu de se perdre.
    val ecranActif = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    DisposableEffect(Unit) { onDispose { ecranActif.set(false) } }
    LaunchedEffect(Unit) {
        ReponseUssdTardive.prendre()?.let { r ->
            ussdCode = r.code
            ussdSim = r.sim
            ussd = UssdState.Response(r.texte)
        }
    }

    LaunchedEffect(ussd) {
        if (ussd == UssdState.Running) {
            delay(30_000)
            if (ussd == UssdState.Running) ussd = UssdState.Failure(R.string.call_ussd_timeout)
        }
    }

    fun taper(c: String) {
        haptic.tap()
        val audio = context.getSystemService(AudioManager::class.java)
        if (audio?.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            toneOf(c[0])?.let { t -> runCatching { tonalites?.startTone(t, 120) } }
        }
        inserer(c)
    }

    /**
     * Session USSD gérée par Android (fenêtre du système, avec saisie des
     * réponses). Android ne donne aux applications que la première réponse
     * d'un code ; un menu à plusieurs étapes (MVola, Orange Money, Airtel
     * Money…) ne peut être mené que dans cette fenêtre (CDC 4).
     */
    fun menuSysteme(code: String, sim: Sim?) {
        ussd = null
        Actions.placeCall(context, code, sim?.account)
    }

    fun lancerUssd(code: String, sim: Sim?) {
        ussdCode = code
        ussdSim = sim
        if (mobileMoney.any { it.second == code }) {
            menuSysteme(code, sim)
            return
        }
        scope.launch {
            // Code qui attend une confirmation (achat d'offre Yas, ou code appris) :
            // fenêtre du système directement, sinon le choix « 1 / 0 » n'arrive jamais.
            if (UssdMenus.parSysteme(code, container.prefs.ussdMenus())) {
                menuSysteme(code, sim)
                return@launch
            }
            ussd = UssdState.Running
            sendUssd(context, code, sim) { etat ->
                if (etat is UssdState.Response && !ecranActif.get()) {
                    ReponseUssdTardive.garder(code, sim, etat.text)
                    return@sendUssd
                }
                // Pas de réponse lisible : c'est presque toujours un menu, que le
                // système sait afficher. On l'ouvre au lieu d'afficher une erreur.
                if (etat is UssdState.Failure && etat.message == R.string.call_ussd_failed) {
                    menuSysteme(code, sim)
                    scope.launch { snackbar.showSnackbar(context.getString(R.string.call_ussd_opened_menu)) }
                } else {
                    ussd = etat
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun messagerieVocale() {
        val vocale = runCatching {
            if (Perms.granted(context, Perms.PHONE_STATE)) context.getSystemService(TelephonyManager::class.java)?.voiceMailNumber else null
        }.getOrNull()
        val telecom = context.getSystemService(TelecomManager::class.java)
        if (Perms.granted(context, Perms.PHONE_STATE) && vocale.isNullOrBlank()) {
            scope.launch { snackbar.showSnackbar(context.getString(R.string.call_voicemail_none)) }
            return
        }
        if (telecom != null && Perms.granted(context, android.Manifest.permission.CALL_PHONE)) {
            runCatching { telecom.placeCall(Uri.fromParts("voicemail", "", null), Bundle()) }
        } else if (!vocale.isNullOrBlank()) {
            Actions.placeCall(context, vocale)
        }
    }

    fun appelerAvecSim(n: String) {
        val sim = simChoisie
        if (sim != null && simsPresentes.size > 1) Actions.placeCall(context, n, sim.account) else appeler(n)
    }

    /** Code d'appareil : il reste sur le téléphone, rien ne part vers le réseau. Faux pour un numéro ou un code réseau. */
    fun executerCode(n: String): Boolean {
        when (val code = CodesComposeur.classer(n)) {
            CodeComposeur.Imei -> identifiants = CodesAppareil.identifiants(context).orEmpty()
            is CodeComposeur.Secret -> {
                val transmis = CodesAppareil.codeSecret(context, code.code) || CodesAppareil.ouvrirComposeurFabricant(context, n)
                if (!transmis) scope.launch { snackbar.showSnackbar(context.getString(R.string.code_fabricant_absent)) }
                remplacer("")
            }
            is CodeComposeur.Fabricant -> {
                if (!CodesAppareil.ouvrirComposeurFabricant(context, n)) {
                    scope.launch { snackbar.showSnackbar(context.getString(R.string.code_fabricant_absent)) }
                }
            }
            CodeComposeur.Reseau, CodeComposeur.Numero -> return false
        }
        return true
    }

    // Comme les composeurs du système : `*#06#` et les codes secrets agissent dès le dernier caractère tapé.
    LaunchedEffect(saisie) {
        if (CodesComposeur.immediat(saisie)) executerCode(saisie.trim())
    }

    fun composer() {
        val n = saisie.trim()
        if (n.isEmpty()) {
            // Comme sur les claviers usuels : un appui sur Appeler à vide rappelle le dernier numéro composé,
            // pas celui du dernier appel reçu.
            recents.firstOrNull { it.type == com.finday.app.data.calls.CallType.OUTGOING }?.let { remplacer(it.number) }
            return
        }
        if (executerCode(n)) return
        if (isSingleShotUssd(n)) {
            if (!permAppel.granted) {
                permAppel.request()
                scope.launch { snackbar.showSnackbar(context.getString(R.string.call_ussd_no_permission)) }
                return
            }
            container.sims.refresh()
            val sims = container.sims.sims.value
            val pref = container.sims.byAccountId(settings.callAccountId)
            val sim = simChoisie ?: pref
            if (sims.size > 1 && sim == null) choixSimUssd = n else lancerUssd(n, sim ?: sims.firstOrNull())
        } else {
            appelerAvecSim(n)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                },
                actions = {
                    // Recharge par carte à gratter : lecture du code par la caméra.
                    IconButton(onClick = { haptic.tap(); navigator.recharge() }) {
                        Icon(Icons.Rounded.DocumentScanner, stringResource(R.string.recharge_scan))
                    }
                    // hasText ne lit pas le contenu : Android n'affiche pas d'avis de lecture du presse-papiers.
                    if (clipboard.hasText()) {
                        IconButton(onClick = {
                            val colle = clipboard.getText()?.text?.let { PhoneNumbers.sanitizeDialString(it) }.orEmpty()
                            if (colle.isNotEmpty()) inserer(colle)
                        }) { Icon(Icons.Rounded.ContentPaste, stringResource(R.string.call_dial_paste)) }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // Suggestions pendant la saisie, sinon mobile money et récents.
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if (saisie.isEmpty()) {
                    // Rangée compacte : les services mobile money des SIM présentes,
                    // pour laisser la place aux appels récents.
                    item(key = "mm") {
                        Column(Modifier.animateItem()) {
                            SectionHeader(stringResource(R.string.call_dial_mobile_money))
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                mobileMoneyFor(simsPresentes).forEach { (nom, code) ->
                                    AssistChip(
                                        onClick = { haptic.tap(); remplacer(code); composer() },
                                        label = { Text(nom + "  " + code) },
                                        leadingIcon = { Icon(Icons.Rounded.AccountBalanceWallet, null, Modifier.size(18.dp)) },
                                    )
                                }
                            }
                            Text(
                                stringResource(R.string.call_dial_mobile_money_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 4.dp),
                            )
                        }
                    }
                    if (recents.isNotEmpty()) {
                        item(key = "rec") { SectionHeader(stringResource(R.string.call_dial_recent)) }
                        items(recents, key = { "r" + it.id }) { e ->
                            val quand = Dates.short(e.date, yesterday = stringResource(R.string.common_yesterday))
                            SuggestionRow(
                                title = e.name ?: PhoneNumbers.pretty(e.number),
                                subtitle = if (e.name != null) PhoneNumbers.pretty(e.number) + " · " + quand else quand,
                                leading = { Avatar(e.name, cleAvatar(e.number, e.name), e.photoUri, size = 40.dp) },
                                modifier = Modifier.animateItem().revealOnScroll(),
                                onClick = { haptic.tap(); remplacer(PhoneNumbers.sanitizeDialString(e.number)) },
                                trailing = {
                                    CallTypeIcon(e.type, Modifier.size(18.dp))
                                    IconButton(onClick = { haptic.tap(); appelerAvecSim(e.number) }) {
                                        Icon(Icons.Rounded.Call, stringResource(R.string.common_call), tint = MaterialTheme.colorScheme.primary)
                                    }
                                },
                            )
                        }
                    }
                } else if (propositions.isNotEmpty()) {
                    item(key = "sug") { SectionHeader(stringResource(R.string.call_dial_suggestions)) }
                    items(propositions, key = { "s" + it.contact.id }) { s ->
                        SuggestionRow(
                            title = s.contact.name,
                            subtitle = PhoneNumbers.pretty(s.number),
                            leading = { Avatar(s.contact.name, s.contact.avatarKey(), s.contact.photoUri, size = 40.dp) },
                            modifier = Modifier.animateItem(),
                            // Avec la SIM choisie sur cet écran, comme les appels récents et le bouton Appeler.
                            onClick = { haptic.tap(); appelerAvecSim(s.number) },
                            trailing = { OperatorTag(s.number, operateurSim, Modifier.padding(end = 4.dp)) },
                        )
                    }
                }
            }

            HorizontalDivider(color = FindayTheme.colors.divider, thickness = 0.6.dp)

            // Numéro saisi : grand, en chiffres de largeur fixe, réduit s'il s'allonge.
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val taille = when {
                    saisie.length <= 11 -> 34.sp
                    saisie.length <= 15 -> 28.sp
                    else -> 22.sp
                }
                if (saisie.isEmpty()) {
                    Text(
                        stringResource(R.string.call_dial_hint),
                        style = TextStyle(fontSize = taille, fontFeatureSettings = "tnum", fontWeight = FontWeight.Normal),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    )
                } else {
                    SaisieAvecCurseur(
                        saisie = saisie,
                        curseur = curseur,
                        style = TextStyle(fontSize = taille, fontFeatureSettings = "tnum", fontWeight = FontWeight.Normal),
                        onPlacer = { p ->
                            haptic.tap()
                            curseur = p.takeIf { it < saisie.length }
                        },
                    )
                }
                // Nom du contact et opérateur du numéro saisi (« Yas », « Orange »…).
                Row(Modifier.heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        exact?.name.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                    if (exact != null && Operators.of(saisie) != null) Spacer(Modifier.width(8.dp))
                    OperatorTag(saisie, operateurSim)
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = saisie.isNotEmpty() && PhoneNumbers.isDialable(saisie) && !PhoneNumbers.isUssd(saisie),
                    // Durées explicites, comme le volet du journal : les ressorts par défaut dépassaient 400 ms.
                    enter = fadeIn(tween(180)) + expandVertically(tween(220)),
                    exit = fadeOut(tween(Mouvement.BREF)) + shrinkVertically(tween(180)),
                ) {
                    Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                        if (exact == null) {
                            TextButton(onClick = { navigator.editContact(number = saisie) }) {
                                Icon(Icons.Rounded.PersonAdd, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.call_dial_add_contact))
                            }
                        }
                        TextButton(onClick = { navigator.conversationWith(saisie) }) {
                            Icon(Icons.Rounded.Sms, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.call_dial_send_sms))
                        }
                    }
                }
            }

            // Clavier 0-9, étoile et dièse (CDC 4).
            // Interligne un peu plus grand : les cadres des touches ne se touchent pas.
            Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                touches.chunked(3).forEach { ligne ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        ligne.forEach { (chiffre, lettres) ->
                            DialKey(
                                digit = chiffre,
                                letters = lettres,
                                onClick = { taper(chiffre) },
                                onLongClick = when (chiffre) {
                                    "0" -> { { haptic.longPress(); inserer("+") } }
                                    "1" -> { { haptic.longPress(); messagerieVocale() } }
                                    else -> null
                                },
                                showVoicemail = chiffre == "1",
                            )
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 10.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                    if (simsPresentes.size > 1) {
                        val sim = simChoisie
                        val libelle = if (sim == null) stringResource(R.string.call_dial_sim_ask) else stringResource(R.string.sim_slot, sim.slotIndex + 1)
                        Column(
                            Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable(onClickLabel = stringResource(R.string.sim_choose)) {
                                    haptic.tap()
                                    // Parcourt les SIM puis « choix à chaque appel », dans cet ordre.
                                    val i = simsPresentes.indexOf(sim)
                                    simChoisie = if (i + 1 < simsPresentes.size) simsPresentes[i + 1] else null
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Rounded.SimCard,
                                null,
                                tint = if (sim != null && sim.color != 0) androidx.compose.ui.graphics.Color(sim.color) else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                            Text(libelle, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                        }
                    }
                }
                Surface(
                    onClick = { composer() },
                    shape = CircleShape,
                    color = FindayTheme.colors.callAccept,
                    contentColor = FindayTheme.colors.onColorFill,
                    modifier = Modifier.size(68.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Call, stringResource(R.string.common_call), Modifier.size(30.dp)) }
                }
                Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.animation.AnimatedVisibility(saisie.isNotEmpty(), enter = fadeIn(tween(150)), exit = fadeOut(tween(Mouvement.BREF))) {
                        @Suppress("DEPRECATION")
                        Icon(
                            Icons.Rounded.Backspace,
                            contentDescription = stringResource(R.string.call_dial_erase),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    onClick = {
                                        haptic.tap()
                                        effacer()
                                    },
                                    onLongClick = {
                                        haptic.longPress()
                                        remplacer("")
                                    },
                                )
                                .padding(16.dp),
                        )
                    }
                }
            }
        }
    }

    choixSimUssd?.let { code ->
        SimPickerDialog(
            sims = container.sims.sims.value,
            onPick = { sim, _ ->
                choixSimUssd = null
                lancerUssd(code, sim)
            },
            onDismiss = { choixSimUssd = null },
            showRemember = false,
        )
    }

    identifiants?.let { liste ->
        IdentifiantsDialog(
            identifiants = liste,
            onCopy = { t -> Actions.copy(context, t, sensitive = true) },
            onFabricant = {
                identifiants = null
                if (!CodesAppareil.ouvrirComposeurFabricant(context, "*#06#")) {
                    scope.launch { snackbar.showSnackbar(context.getString(R.string.code_fabricant_absent)) }
                }
            },
            onAPropos = {
                identifiants = null
                CodesAppareil.ouvrirAPropos(context)
            },
            onDismiss = { identifiants = null },
        )
    }

    ussd?.let { etat ->
        UssdDialog(
            state = etat,
            onCopy = { t -> Actions.copy(context, t, sensitive = true) },
            onInteractive = {
                ussd = null
                val code = ussdCode
                // Il fallait répondre à ce code : la prochaine fois, fenêtre du système d'emblée.
                container.scope.launch { container.prefs.retenirUssdMenu(code) }
                Actions.placeCall(context, code, ussdSim?.account)
            },
            onDismiss = {
                ussd = null
                ussdCode = ""
            },
        )
    }
}

private const val MAX_SAISIE = 40

/**
 * Numéro tapé, avec un curseur clignotant. Un toucher place le curseur à
 * l'endroit visé : le chiffre suivant s'y insère, l'effacement retire celui
 * qui le précède. Un appui long saisit le curseur : il suit alors le doigt
 * en glissant, avec un léger retour à chaque chiffre franchi, puis se pose
 * entre deux chiffres au lâcher. Sans toucher, il reste en fin de saisie.
 */
@Composable
private fun SaisieAvecCurseur(saisie: String, curseur: Int?, style: TextStyle, onPlacer: (Int) -> Unit) {
    val affiche = CurseurSaisie.affichage(saisie, PhoneNumbers.pretty(saisie))
    val position = CurseurSaisie.versAffichage(affiche, (curseur ?: saisie.length).coerceIn(0, saisie.length))
    var mise by remember { mutableStateOf<TextLayoutResult?>(null) }
    val couleurCurseur = MaterialTheme.colorScheme.primary
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val placer by rememberUpdatedState(onPlacer)
    // Relu à chaque geste : les détecteurs ne sont recréés que si le texte change.
    val positionActuelle by rememberUpdatedState((curseur ?: saisie.length).coerceIn(0, saisie.length))
    // Doigt posé sur le curseur saisi par appui long ; null hors glissement.
    var doigt by remember { mutableStateOf<Offset?>(null) }
    // Abscisse affichée du curseur : elle glisse vers sa place au lieu de sauter.
    val xCurseur = remember { Animatable(Float.NaN) }
    // `mise` date de la mise en page précédente : son texte peut être plus court que
    // `affiche` (2e chiffre tapé), donc la position se borne à SON texte.
    val cible = mise?.takeIf { affiche.isNotEmpty() || position == 0 }
        ?.let { it.getCursorRect(position.coerceIn(0, it.layoutInput.text.length)) }
    LaunchedEffect(cible?.left, doigt == null) {
        val c = cible ?: return@LaunchedEffect
        if (doigt != null) return@LaunchedEffect
        if (xCurseur.value.isNaN()) xCurseur.snapTo(c.left) else xCurseur.animateTo(c.left, Mouvement.standard(Mouvement.BREF))
    }
    // Clignotement franc, comme un champ de saisie : visible une demi-seconde, éteint une demi-seconde.
    val clignote = rememberInfiniteTransition(label = "curseur")
    val visible by clignote.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 1000
                1f at 0
                1f at 499
                0f at 500
                0f at 999
            },
        ),
        label = "clignotement",
    )

    /** Place le curseur sous le doigt ; un retour léger à chaque chiffre franchi. */
    fun placerSous(o: Offset) {
        val m = mise ?: return
        val brut = CurseurSaisie.versBrut(affiche, m.getOffsetForPosition(o))
        if (brut != positionActuelle) {
            haptics.tick()
            placer(brut)
        }
    }

    Text(
        affiche,
        style = style,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        textAlign = TextAlign.Center,
        onTextLayout = { mise = it },
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .pointerInput(affiche) {
                detectTapGestures { o ->
                    val m = mise ?: return@detectTapGestures
                    placer(CurseurSaisie.versBrut(affiche, m.getOffsetForPosition(o)))
                }
            }
            .pointerInput(affiche) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { o ->
                        haptics.longPress()
                        doigt = o
                        placerSous(o)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        doigt = change.position
                        placerSous(change.position)
                    },
                    onDragEnd = {
                        // Le curseur part de sous le doigt et glisse jusqu'à sa place entre deux chiffres.
                        val d = doigt
                        val m = mise
                        if (d != null && m != null && affiche.isNotEmpty()) {
                            val ligne = m.getLineForVerticalPosition(d.y)
                            val x = d.x.coerceIn(m.getLineLeft(ligne), m.getLineRight(ligne))
                            scope.launch { xCurseur.snapTo(x) }
                        }
                        doigt = null
                    },
                    onDragCancel = { doigt = null },
                )
            }
            .drawWithContent {
                drawContent()
                val m = mise ?: return@drawWithContent
                val d = doigt
                val epaisseur = 2.dp.toPx()
                if (d != null && affiche.isNotEmpty()) {
                    // Pendant le glissement : curseur fixe sous le doigt, avec une poignée ronde dessous.
                    val ligne = m.getLineForVerticalPosition(d.y)
                    val x = d.x.coerceIn(m.getLineLeft(ligne), m.getLineRight(ligne))
                    val haut = m.getLineTop(ligne) + 3.dp.toPx()
                    val bas = m.getLineBottom(ligne) - 3.dp.toPx()
                    drawLine(couleurCurseur, Offset(x, haut), Offset(x, bas), strokeWidth = epaisseur)
                    drawCircle(couleurCurseur, radius = 5.dp.toPx(), center = Offset(x, bas + 6.dp.toPx()))
                    return@drawWithContent
                }
                if (visible < 0.5f) return@drawWithContent
                val r = m.getCursorRect(position.coerceIn(0, m.layoutInput.text.length))
                val x = (if (xCurseur.value.isNaN()) r.left else xCurseur.value) + 1.dp.toPx()
                drawLine(couleurCurseur, Offset(x, r.top + 3.dp.toPx()), Offset(x, r.bottom - 3.dp.toPx()), strokeWidth = epaisseur)
            },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialKey(digit: String, letters: String, onClick: () -> Unit, onLongClick: (() -> Unit)?, showVoicemail: Boolean) {
    // TalkBack lit le chiffre et ses lettres, et nomme l'appui long :
    // messagerie vocale sur le 1, « + » sur le 0 (CDC 4, 20).
    val description = if (letters.isBlank() || showVoicemail) digit else "$digit, ${letters.toList().joinToString(" ")}"
    val libelleLong = when (digit) {
        "1" -> stringResource(R.string.call_voicemail)
        "0" -> stringResource(R.string.a11y_insert_plus)
        else -> null
    }
    // Les chiffres sont encadrés d'un filet : la touche se repère d'un coup d'œil ; « * » et « # » restent nus.
    val chiffre = digit.length == 1 && digit[0].isDigit()
    val cadre = MaterialTheme.colorScheme.outlineVariant
    Column(
        Modifier
            .width(84.dp)
            .heightIn(min = 62.dp)
            .clip(CircleShape)
            .then(if (chiffre) Modifier.border(1.dp, cadre, CircleShape) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = libelleLong)
            .semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(digit, fontSize = 28.sp, fontWeight = FontWeight.Normal, style = TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.clearAndSetSemantics { })
        if (showVoicemail) {
            Icon(Icons.Rounded.Voicemail, stringResource(R.string.call_voicemail), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(
                letters,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // Hauteur minimale plutôt que fixe : les lettres restent entières en grand texte (CDC 20).
                modifier = Modifier.heightIn(min = 14.dp).clearAndSetSemantics { },
            )
        }
    }
}

@Composable
private fun SuggestionRow(
    title: String,
    subtitle: String,
    leading: @Composable () -> Unit,
    modifier: Modifier,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { leading() }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        if (trailing != null) trailing()
    }
}

/**
 * Identifiants de l'appareil (`*#06#`). Liste vide : Android ne les donne qu'au composeur
 * du fabricant ; la fenêtre l'explique et mène vers lui ou vers « À propos du téléphone ».
 */
@Composable
private fun IdentifiantsDialog(
    identifiants: List<Pair<Int, String>>,
    onCopy: (String) -> Unit,
    onFabricant: () -> Unit,
    onAPropos: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.code_imei_titre), modifier = Modifier.semantics { heading() }) },
        text = {
            if (identifiants.isEmpty()) {
                Text(stringResource(R.string.code_imei_refuse), style = MaterialTheme.typography.bodyLarge)
            } else {
                Column {
                    identifiants.forEach { (emplacement, valeur) ->
                        Text(
                            stringResource(R.string.code_imei_emplacement, emplacement),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SelectionContainer {
                            Text(valeur, style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        },
        confirmButton = {
            if (identifiants.isEmpty()) {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = onFabricant) { Text(stringResource(R.string.code_ouvrir_fabricant)) }
                    TextButton(onClick = onAPropos) { Text(stringResource(R.string.code_a_propos)) }
                }
            } else {
                TextButton(onClick = { onCopy(identifiants.joinToString("\n") { it.second }) }) { Text(stringResource(R.string.common_copy)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } },
    )
}

/** Réponse USSD dans une fenêtre lisible (CDC 4). */
@Composable
private fun UssdDialog(state: UssdState, onCopy: (String) -> Unit, onInteractive: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.call_ussd_title), modifier = Modifier.semantics { heading() }) },
        text = {
            when (state) {
                UssdState.Running -> Row(verticalAlignment = Alignment.CenterVertically) {
                    FindayLoader(size = 32.dp)
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(R.string.call_ussd_running), style = MaterialTheme.typography.bodyLarge)
                }
                is UssdState.Response -> Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    SelectionContainer {
                        Text(state.text, style = MaterialTheme.typography.bodyLarge)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.call_ussd_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                is UssdState.Failure -> Text(
                    if (state.code != null) stringResource(state.message, state.code) else stringResource(state.message),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        },
        confirmButton = {
            Row {
                if (state is UssdState.Response) {
                    TextButton(onClick = { onCopy(state.text) }) { Text(stringResource(R.string.common_copy)) }
                }
                if (state !is UssdState.Running) {
                    TextButton(onClick = onInteractive) { Text(stringResource(R.string.call_ussd_reply)) }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } },
    )
}
