package com.finday.app.ui.onboarding

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.SimCard
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Roles
import com.finday.app.core.ui.FindayLogo
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.unichat.EtatCompte
import com.finday.app.ui.settings.Reliability
import kotlinx.coroutines.launch

private const val ETAPES = 6

/** Étape de la messagerie Internet : après les autorisations, qui donnent le numéro de la SIM. */
private const val ETAPE_INTERNET = 4

/**
 * Premier lancement (CDC 2, 13, 16.2, 19) : on explique chaque choix au
 * moment où il est demandé, et chaque étape peut être remise à plus tard.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val container = context.app
    var etape by rememberSaveable { mutableStateOf(0) }
    var smsParDefaut by remember { mutableStateOf(Roles.isDefaultSms(context)) }
    var telParDefaut by remember { mutableStateOf(Roles.isDefaultDialer(context)) }
    var batterieOk by remember { mutableStateOf(Reliability.isIgnoringBatteryOptimizations(context)) }
    var autorisationsDemandees by rememberSaveable { mutableStateOf(false) }
    var rafraichir by remember { mutableIntStateOf(0) }

    val demandees = remember(telParDefaut) {
        // READ_PHONE_NUMBERS : sans elle, Android 13 et plus taisent le numéro de la SIM,
        // et la messagerie Internet ne peut plus s'activer en un geste.
        // Journal d'appels : seulement si Finday est l'application Téléphone. Google Play
        // n'admet READ_CALL_LOG que pour elle ; le rôle refusé, l'onglet Appels le reproposera.
        (Perms.CONTACTS + (if (telParDefaut) Perms.CALL_LOG else emptyArray<String>()) + Perms.PHONE_STATE + Perms.NOTIFICATIONS +
            arrayOf(android.Manifest.permission.READ_PHONE_NUMBERS))
    }
    val etatInternet by container.internet.etat.collectAsStateWithLifecycle()
    val activationEnCours by container.activation.enCours.collectAsStateWithLifecycle()
    var numero by rememberSaveable { mutableStateOf("") }
    // Le numéro n'est lisible qu'une fois l'autorisation accordée : on le cherche en arrivant à l'étape.
    LaunchedEffect(etape) {
        if (etape == ETAPE_INTERNET && numero.isEmpty()) {
            container.activation.numeroDetecte()?.let { if (numero.isEmpty()) numero = PhoneNumbers.pretty(it) }
        }
    }
    val internetActif = etatInternet !is EtatCompte.Deconnecte || activationEnCours

    LifecycleResumeEffect(Unit) {
        smsParDefaut = Roles.isDefaultSms(context)
        telParDefaut = Roles.isDefaultDialer(context)
        batterieOk = Reliability.isIgnoringBatteryOptimizations(context)
        rafraichir++
        onPauseOrDispose { }
    }

    fun suivant() {
        if (etape < ETAPES - 1) etape++ else terminer(container, onDone)
    }

    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        smsParDefaut = Roles.isDefaultSms(context)
        telParDefaut = Roles.isDefaultDialer(context)
        // Rôle accordé : on avance sans demander un geste de plus.
        if ((etape == 1 && smsParDefaut) || (etape == 2 && telParDefaut)) suivant()
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        autorisationsDemandees = true
        rafraichir++
        suivant()
    }

    // Sans écran de rôle sur l'appareil, l'étape est simplement passée.
    fun demanderRole(intent: android.content.Intent?) {
        if (intent == null) {
            suivant()
        } else {
            runCatching { roleLauncher.launch(intent) }
        }
    }

    BackHandler(enabled = etape > 0) { etape-- }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            StepIndicator(etape, Modifier.padding(start = 28.dp, top = 24.dp))
            AnimatedContent(
                targetState = etape,
                transitionSpec = {
                    val sens = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(300)) { it / 6 * sens } + fadeIn(tween(300))) togetherWith
                        (slideOutHorizontally(tween(200)) { -it / 6 * sens } + fadeOut(tween(200)))
                },
                label = "etape",
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) { e ->
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 28.dp, vertical = 24.dp),
                ) {
                    when (e) {
                        0 -> Welcome()
                        1 -> RoleStep(
                            icon = Icons.Outlined.Sms,
                            title = stringResource(R.string.onb_sms_title),
                            points = listOf(
                                stringResource(R.string.onb_sms_point1),
                                stringResource(R.string.onb_sms_point2),
                                stringResource(R.string.onb_sms_point3),
                            ),
                            granted = smsParDefaut,
                        )
                        2 -> RoleStep(
                            icon = Icons.Outlined.Call,
                            title = stringResource(R.string.onb_dialer_title),
                            points = listOf(
                                stringResource(R.string.onb_dialer_point1),
                                stringResource(R.string.onb_dialer_point2),
                                stringResource(R.string.onb_dialer_point3),
                            ),
                            granted = telParDefaut,
                        )
                        3 -> {
                            // Lecture à chaque passage : l'utilisateur a pu répondre entre-temps.
                            val r = rafraichir
                            PermissionsStep(
                                contacts = Perms.granted(context, Perms.CONTACTS) && r >= 0,
                                callLog = if (telParDefaut) Perms.granted(context, Perms.CALL_LOG) else null,
                                phone = Perms.granted(context, Perms.PHONE_STATE),
                                notifications = Perms.granted(context, Perms.NOTIFICATIONS),
                                refused = autorisationsDemandees && !Perms.granted(context, demandees),
                            )
                        }
                        ETAPE_INTERNET -> InternetStep(
                            numero = numero,
                            onNumero = { numero = it },
                            actif = internetActif,
                        )
                        else -> ReliabilityStep(batterieOk)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (etape in 1..ETAPE_INTERNET && !(etape == ETAPE_INTERNET && internetActif)) {
                    TextButton(onClick = { suivant() }) { Text(stringResource(R.string.onb_later)) }
                }
                Spacer(Modifier.weight(1f))
                val choix: Pair<String, () -> Unit> = when (etape) {
                    0 -> stringResource(R.string.onb_start) to { suivant() }
                    1 -> if (smsParDefaut) {
                        stringResource(R.string.onb_continue) to { suivant() }
                    } else {
                        stringResource(R.string.role_sms_action) to { demanderRole(Roles.requestSmsIntent(context)) }
                    }
                    2 -> if (telParDefaut) {
                        stringResource(R.string.onb_continue) to { suivant() }
                    } else {
                        stringResource(R.string.role_dialer_action) to { demanderRole(Roles.requestDialerIntent(context)) }
                    }
                    3 -> if (Perms.granted(context, demandees) && rafraichir >= 0) {
                        stringResource(R.string.onb_continue) to { suivant() }
                    } else {
                        stringResource(R.string.perm_allow) to { permLauncher.launch(demandees) }
                    }
                    ETAPE_INTERNET -> if (internetActif || numero.count(Char::isDigit) < 9) {
                        stringResource(R.string.onb_continue) to { suivant() }
                    } else {
                        // Le geste de consentement (CDC 17) : le reste se fait sans l'utilisateur.
                        stringResource(R.string.internet_activate) to {
                            container.activation.lancer(numero)
                            suivant()
                        }
                    }
                    else -> stringResource(R.string.onb_finish) to { terminer(container, onDone) }
                }
                val (libelle, action) = choix
                Button(onClick = action) { Text(libelle) }
            }
        }
    }
}

/**
 * Fin de l'accueil. L'écriture passe par la portée de l'application : celle
 * de l'écran est annulée dès qu'on le quitte, avant que la préférence soit
 * enregistrée.
 */
private fun terminer(container: com.finday.app.AppContainer, onDone: () -> Unit) {
    onDone()
    container.scope.launch { container.prefs.setOnboardingDone(true) }
}

@Composable
private fun StepIndicator(current: Int, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(ETAPES) { i ->
            val largeur by animateDpAsState(if (i == current) 22.dp else 8.dp, tween(220), label = "pastille")
            Box(
                Modifier
                    .height(6.dp)
                    .width(largeur)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (i <= current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
}

@Composable
private fun Welcome() {
    Spacer(Modifier.height(24.dp))
    FindayLogo(size = 88.dp, animate = true)
    Spacer(Modifier.height(28.dp))
    Text(stringResource(R.string.onb_welcome_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.onb_welcome_text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(28.dp))
    Promise(Icons.Outlined.Lock, stringResource(R.string.onb_promise_local), stringResource(R.string.onb_promise_local_text))
    Promise(Icons.Outlined.Forum, stringResource(R.string.onb_promise_unified), stringResource(R.string.onb_promise_unified_text))
    Promise(Icons.Outlined.Dialpad, stringResource(R.string.onb_promise_ussd), stringResource(R.string.onb_promise_ussd_text))
}

@Composable
private fun Promise(icon: ImageVector, title: String, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StepTitle(icon: ImageVector, title: String) {
    Spacer(Modifier.height(24.dp))
    Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
    Spacer(Modifier.height(16.dp))
    Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun RoleStep(icon: ImageVector, title: String, points: List<String>, granted: Boolean) {
    StepTitle(icon, title)
    points.forEach { p ->
        Row(Modifier.padding(vertical = 6.dp)) {
            Text("–", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(p, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (granted) {
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.onb_role_done), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun PermissionsStep(contacts: Boolean, callLog: Boolean?, phone: Boolean, notifications: Boolean, refused: Boolean) {
    StepTitle(Icons.Outlined.Contacts, stringResource(R.string.onb_perms_title))
    Text(stringResource(R.string.onb_perms_text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(12.dp))
    PermLine(Icons.Outlined.Contacts, stringResource(R.string.perm_contacts_title), stringResource(R.string.perm_contacts_text), contacts)
    // Null : Finday n'est pas l'application Téléphone, le journal d'appels n'est pas demandé.
    if (callLog != null) {
        PermLine(Icons.Outlined.History, stringResource(R.string.perm_calllog_title), stringResource(R.string.perm_calllog_text), callLog)
    }
    PermLine(Icons.Outlined.SimCard, stringResource(R.string.onb_perm_sim), stringResource(R.string.onb_perm_sim_text), phone)
    if (Perms.NOTIFICATIONS.isNotEmpty()) {
        PermLine(Icons.Outlined.Notifications, stringResource(R.string.perm_notifications_title), stringResource(R.string.perm_notifications_text), notifications)
    }
    if (refused) {
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.onb_perms_refused), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Messagerie Internet proposée dès l'accueil. Le numéro est déjà rempli
 * quand la SIM ou la fiche « Moi » le donne ; « Activer » suffit ensuite.
 */
@Composable
private fun InternetStep(numero: String, onNumero: (String) -> Unit, actif: Boolean) {
    StepTitle(Icons.Outlined.Cloud, stringResource(R.string.onb_internet_title))
    listOf(
        stringResource(R.string.onb_internet_point1),
        stringResource(R.string.onb_internet_point2),
        stringResource(R.string.onb_internet_point3),
    ).forEach { p ->
        Row(Modifier.padding(vertical = 6.dp)) {
            Text("–", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(p, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Spacer(Modifier.height(16.dp))
    if (actif) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.onb_internet_done), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
    } else {
        OutlinedTextField(
            value = numero,
            onValueChange = onNumero,
            label = { Text(stringResource(R.string.internet_phone)) },
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.PhoneAndroid, null) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            supportingText = { Text(stringResource(R.string.onb_internet_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
        // Information avant le geste « Activer » : la découverte des contacts part seule à la connexion.
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.conf_decouverte_activation),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PermLine(icon: ImageVector, title: String, text: String, granted: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Icon(
            if (granted) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = stringResource(if (granted) R.string.set_perm_granted else R.string.onb_perm_missing),
            tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun ReliabilityStep(batteryOk: Boolean) {
    val context = LocalContext.current
    val fabricant = remember { Reliability.manufacturerWithAutostart() }
    StepTitle(Icons.Outlined.BatteryAlert, stringResource(R.string.onb_reliability_title))
    Text(stringResource(R.string.onb_reliability_text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(12.dp))
    ActionLine(
        icon = Icons.Outlined.BatteryAlert,
        title = stringResource(R.string.set_battery),
        text = stringResource(if (batteryOk) R.string.set_battery_ok else R.string.set_battery_text),
        done = batteryOk,
        onClick = { Reliability.openBatterySettings(context) },
    )
    if (fabricant != null) {
        ActionLine(
            icon = Icons.Outlined.PlayCircleOutline,
            title = stringResource(R.string.set_autostart),
            text = stringResource(R.string.set_autostart_text, fabricant),
            done = false,
            onClick = { Reliability.openAutostartSettings(context) },
        )
    }
    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.onb_reliability_later), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ActionLine(icon: ImageVector, title: String, text: String, done: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (done) {
            Spacer(Modifier.width(12.dp))
            Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        }
    }
}
