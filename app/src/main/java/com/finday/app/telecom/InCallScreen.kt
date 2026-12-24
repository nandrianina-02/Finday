package com.finday.app.telecom

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telecom.CallAudioState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddIcCall
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.CallMerge
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.SwapCalls
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.MainActivity
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.enregistrement.Enregistreur
import com.finday.app.core.appel.FondPhotoAppel
import com.finday.app.core.appel.OndesAppel
import com.finday.app.core.appel.PhotosAppel
import com.finday.app.core.appel.rememberPhotoAppel
import com.finday.app.core.appel.sautAppel
import com.finday.app.core.system.Perms
import com.finday.app.core.theme.FindayTheme
import com.finday.app.ui.enregistrements.BoutonEnregistrement
import com.finday.app.ui.enregistrements.rememberBasculeEnregistrement
import com.finday.app.core.ui.Actions
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.AvatarKind
import com.finday.app.core.ui.rememberCallLauncher
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.ui.calls.rememberContactFor
import com.finday.app.ui.calls.cleAvatar
import kotlinx.coroutines.delay

/**
 * Interface d'appel de Finday (CDC 4 bis) : appel entrant, appel en cours et
 * résumé de fin d'appel. L'état vient de [CallManager] ; aucune action n'est
 * simulée, chaque bouton n'apparaît actif que si Telecom l'autorise.
 */
@Composable
fun InCallScreen(onFinish: () -> Unit) {
    val calls by CallManager.calls.collectAsStateWithLifecycle()
    val ended by CallManager.ended.collectAsStateWithLifecycle()
    val ringing = calls.firstOrNull { it.isRinging }
    val primary = CallManager.primary(calls)

    LaunchedEffect(calls.isEmpty(), ended) {
        if (calls.isEmpty()) {
            if (ended != null) delay(3000)
            onFinish()
        }
    }

    Surface(color = FindayTheme.colors.callBackground, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxSize()) {
        val ecran = when {
            primary != null -> "en_cours"
            ringing != null -> "entrant"
            else -> "fin"
        }
        AnimatedContent(
            targetState = ecran,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
            label = "ecran_appel",
        ) { e ->
            Box(Modifier.fillMaxSize().then(if (e == "entrant") Modifier else Modifier.statusBarsPadding().navigationBarsPadding())) {
                when (e) {
                    "entrant" -> ringing?.let { IncomingCall(it) }
                    "en_cours" -> primary?.let { OngoingCall(it, calls, ringing) }
                    else -> ended?.let { EndedSummary(it, onFinish) }
                }
            }
        }
    }
}

@Composable
private fun simLabel(info: CallInfo): String? {
    val sims = LocalContext.current.app.sims
    return sims.shortLabel(sims.byAccountId(info.account?.id))
}

@Composable
private fun CallerHeader(
    info: CallInfo,
    status: String,
    avatarSize: Dp,
    /** Photo plein écran derrière : texte blanc, et la photo remplace l'avatar rond. */
    surPhoto: Boolean = false,
    /** Ondes autour de l'avatar pendant que l'appel sonne. */
    ondes: Boolean = false,
) {
    val contact = rememberContactFor(info.number.takeIf { !info.isHidden })
    val titre = when {
        info.isHidden -> stringResource(R.string.common_private_number)
        contact != null -> contact.name
        else -> PhoneNumbers.pretty(info.number)
    }
    val secondaire = if (surPhoto) FindayTheme.colors.onPhoto.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(status, style = MaterialTheme.typography.bodyLarge, color = secondaire)
        Spacer(Modifier.height(24.dp))
        if (!surPhoto) {
            Box(contentAlignment = Alignment.Center) {
                if (ondes) OndesAppel(MaterialTheme.colorScheme.primary, avatarSize * 1.9f, avatarSize / 2)
                Avatar(
                    name = if (info.isConference) null else contact?.name,
                    key = cleAvatar(info.number, contact?.name),
                    photoUri = contact?.photoUri,
                    size = avatarSize,
                    kind = if (info.isConference) AvatarKind.GROUP else AvatarKind.PERSON,
                )
            }
            Spacer(Modifier.height(18.dp))
        } else {
            Spacer(Modifier.height(avatarSize / 2))
        }
        Text(
            if (info.isConference) stringResource(R.string.call_conference) else titre,
            style = MaterialTheme.typography.headlineMedium,
            color = if (surPhoto) FindayTheme.colors.onPhoto else Color.Unspecified,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (contact != null && !info.isHidden && !info.isConference) {
            Spacer(Modifier.height(4.dp))
            Text(PhoneNumbers.pretty(info.number), style = MaterialTheme.typography.bodyLarge, color = secondaire)
        }
    }
}

/** Bouton rond d'action d'appel, avec son libellé dessous. */
@Composable
private fun RoundAction(
    icon: ImageVector,
    label: String,
    color: Color,
    contentColor: Color,
    size: Dp = 72.dp,
    /** Couleur du libellé ; null : couleur secondaire du thème (blanc sur une photo plein écran). */
    labelColor: Color? = null,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(onClick = onClick, shape = CircleShape, color = color, contentColor = contentColor, modifier = Modifier.size(size)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = label, modifier = Modifier.size(size * 0.42f)) }
        }
        Spacer(Modifier.height(8.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = labelColor ?: MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.clearAndSetSemantics { })
    }
}

/** Halo qui « respire » lentement autour du bouton Répondre, avec les ondes de l'avatar et le saut du bouton. */
@Composable
private fun BreathingHalo(color: Color, size: Dp) {
    val t = rememberInfiniteTransition(label = "halo")
    val p = t.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart), label = "p")
    Canvas(Modifier.requiredSize(size)) {
        val base = this.size.minDimension / 2f / 1.5f
        drawCircle(color.copy(alpha = 0.32f * (1f - p.value)), radius = base * (1f + 0.5f * p.value))
    }
}

@Composable
private fun IncomingCall(info: CallInfo) {
    val sim = simLabel(info)
    var messages by remember { mutableStateOf(false) }
    // Photo plein écran si elle est configurée pour ce numéro, ou pour tous les contacts.
    val numero = info.number.takeIf { !info.isHidden && !info.isConference }
    val contact = rememberContactFor(numero)
    val photo = rememberPhotoAppel(listOf(PhotosAppel.cleTelephone(numero)), contact?.photoUri).takeIf { numero != null }
    if (photo != null) FondPhotoAppel(photo)
    val libelles = if (photo != null) FindayTheme.colors.onPhoto else null
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(56.dp))
        CallerHeader(
            info,
            if (sim != null) stringResource(R.string.call_incoming_on_sim, sim) else stringResource(R.string.call_incoming),
            avatarSize = 112.dp,
            surPhoto = photo != null,
            ondes = true,
        )
        Spacer(Modifier.weight(1f))
        if (!info.isHidden) {
            TextButton(
                onClick = { messages = true },
                colors = if (photo != null) ButtonDefaults.textButtonColors(contentColor = FindayTheme.colors.onPhoto) else ButtonDefaults.textButtonColors(),
            ) {
                Icon(Icons.Rounded.Sms, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.call_reply_sms))
            }
            Spacer(Modifier.height(20.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            RoundAction(Icons.Rounded.CallEnd, stringResource(R.string.call_decline), FindayTheme.colors.callDecline, FindayTheme.colors.onColorFill, labelColor = libelles) {
                CallManager.reject(info)
            }
            Box(contentAlignment = Alignment.TopCenter) {
                Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                    BreathingHalo(FindayTheme.colors.callAccept, 120.dp)
                }
                Box(Modifier.sautAppel()) {
                    RoundAction(Icons.Rounded.Call, stringResource(R.string.call_accept), FindayTheme.colors.callAccept, FindayTheme.colors.onColorFill, labelColor = libelles) {
                        CallManager.answer(info)
                    }
                }
            }
        }
        Spacer(Modifier.height(48.dp))
    }
    if (messages) {
        RejectWithMessageDialog(onDismiss = { messages = false }) { texte ->
            messages = false
            CallManager.rejectWithMessage(info, texte)
        }
    }
}

/** Rejet avec SMS rapide personnalisable (CDC 4 bis). */
@Composable
private fun RejectWithMessageDialog(onDismiss: () -> Unit, onSend: (String) -> Unit) {
    val container = LocalContext.current.app
    val modeles by produceState(emptyList<String>()) {
        value = container.db.quickReplies().list("reject").map { it.text }
    }
    var libre by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.call_reject_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                modeles.forEach { m ->
                    Text(
                        m,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { onSend(m) }.padding(vertical = 12.dp),
                    )
                    HorizontalDivider(color = FindayTheme.colors.divider)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = libre,
                    onValueChange = { libre = it },
                    label = { Text(stringResource(R.string.call_reject_custom)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSend(libre.trim()) }, enabled = libre.isNotBlank()) { Text(stringResource(R.string.call_reject_send)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    return now
}

@Suppress("DEPRECATION")
@Composable
private fun OngoingCall(primary: CallInfo, calls: List<CallInfo>, waiting: CallInfo?) {
    val context = LocalContext.current
    val audio by CallManager.audio.collectAsStateWithLifecycle()
    var clavier by remember { mutableStateOf(false) }
    var sortieAudio by remember { mutableStateOf(false) }
    val now = rememberNow()
    val autres = calls.filter { it.id != primary.id && !it.isRinging }

    val statut = when {
        primary.isHolding -> stringResource(R.string.call_on_hold)
        primary.isDialing -> stringResource(if (primary.state == android.telecom.Call.STATE_DIALING) R.string.call_dialing else R.string.call_connecting)
        primary.connectTime > 0 -> Dates.chrono(((now - primary.connectTime) / 1000).coerceAtLeast(0))
        else -> stringResource(R.string.call_connecting)
    }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(40.dp))
        CallerHeader(primary, statut, avatarSize = 96.dp)

        // Enregistrement (appel téléphonique : micro seul, haut-parleur activé) ; le voyant reste visible tant qu'il dure.
        val enregistreur = context.app.enregistreur
        val etatEnreg by enregistreur.etat.collectAsStateWithLifecycle()
        val cleEnreg = Enregistreur.cleGsm(primary)
        val enregistre = etatEnreg.actif && etatEnreg.cle == cleEnreg
        val basculerEnreg = rememberBasculeEnregistrement(gsm = true, cle = cleEnreg) {
            enregistreur.demarrerGsm(cleEnreg, if (primary.isHidden) "" else primary.number, !primary.isIncoming)
        }
        // Mode automatique (désactivé par défaut) : démarre une fois l'appel décroché.
        LaunchedEffect(primary.id, primary.isActive) {
            if (primary.isActive) enregistreur.demarrerAutoGsm(primary)
        }
        Spacer(Modifier.height(14.dp))
        BoutonEnregistrement(
            actif = enregistre,
            depuis = etatEnreg.depuis,
            explication = R.string.enreg_gsm_explication,
            enabled = primary.isActive || enregistre,
            onClick = basculerEnreg,
        )

        // Deuxième appel en attente : un tap permute (CDC 4 bis).
        autres.forEach { o ->
            val c = rememberContactFor(o.number.takeIf { !o.isHidden })
            val qui = if (o.isHidden) stringResource(R.string.common_private_number) else c?.name ?: PhoneNumbers.pretty(o.number)
            Spacer(Modifier.height(16.dp))
            Surface(
                onClick = { CallManager.swap() },
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.padding(horizontal = 24.dp).fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Pause, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.call_other_on_hold, qui), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.SwapCalls, stringResource(R.string.call_swap), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // Appel en attente pendant la communication.
        if (waiting != null) {
            val c = rememberContactFor(waiting.number.takeIf { !waiting.isHidden })
            val qui = if (waiting.isHidden) stringResource(R.string.common_private_number) else c?.name ?: PhoneNumbers.pretty(waiting.number)
            Spacer(Modifier.height(16.dp))
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.padding(horizontal = 24.dp).fillMaxWidth()) {
                Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.call_waiting, qui), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Surface(onClick = { CallManager.reject(waiting) }, shape = CircleShape, color = FindayTheme.colors.callDecline, contentColor = FindayTheme.colors.onColorFill, modifier = Modifier.size(40.dp)) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.CallEnd, stringResource(R.string.call_decline), modifier = Modifier.size(20.dp)) }
                    }
                    Spacer(Modifier.width(10.dp))
                    Surface(onClick = { CallManager.answer(waiting) }, shape = CircleShape, color = FindayTheme.colors.callAccept, contentColor = FindayTheme.colors.onColorFill, modifier = Modifier.size(40.dp)) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Call, stringResource(R.string.call_accept), modifier = Modifier.size(20.dp)) }
                    }
                }
            }
        }

        // Participants d'une conférence.
        if (primary.isConference && primary.children.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Column(Modifier.padding(horizontal = 24.dp).fillMaxWidth()) {
                Text(stringResource(R.string.call_participants), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                primary.children.forEach { child ->
                    val c = rememberContactFor(child.number.takeIf { !child.isHidden })
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c?.name, cleAvatar(child.number, c?.name), c?.photoUri, size = 32.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            if (child.isHidden) stringResource(R.string.common_private_number) else c?.name ?: PhoneNumbers.pretty(child.number),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (child.canSeparate) {
                            TextButton(onClick = { CallManager.separate(child) }) { Text(stringResource(R.string.call_separate)) }
                        }
                        Surface(onClick = { child.call.disconnect() }, shape = CircleShape, color = Color.Transparent, contentColor = FindayTheme.colors.callDecline, modifier = Modifier.size(36.dp)) {
                            Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.CallEnd, stringResource(R.string.call_hangup), modifier = Modifier.size(18.dp)) }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.weight(1f))

        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            ControlGrid(
                primary = primary,
                calls = calls,
                audio = audio,
                onKeypad = { clavier = true },
                onAudio = { sortieAudio = true },
                onAdd = {
                    context.startActivity(
                        Intent(context, MainActivity::class.java)
                            .setAction(MainActivity.ACTION_DIALPAD)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
                modifier = Modifier.alpha(if (clavier) 0f else 1f),
            )
            androidx.compose.animation.AnimatedVisibility(
                visible = clavier,
                enter = slideInVertically(tween(240)) { it / 4 } + fadeIn(tween(200)),
                exit = slideOutVertically(tween(200)) { it / 4 } + fadeOut(tween(160)),
            ) {
                DtmfKeypad(primary, onClose = { clavier = false })
            }
        }

        Spacer(Modifier.height(20.dp))
        RoundAction(Icons.Rounded.CallEnd, stringResource(R.string.call_hangup), FindayTheme.colors.callDecline, FindayTheme.colors.onColorFill) {
            CallManager.hangup(primary)
        }
        Spacer(Modifier.height(36.dp))
    }

    if (sortieAudio) {
        AudioRouteDialog(audio, onDismiss = { sortieAudio = false })
    }
}

/** Case de la grille de commandes : cercle plein quand l'option est active. */
@Composable
private fun ControlTile(
    icon: ImageVector,
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    /** Option à deux états (muet, haut-parleur, attente) : TalkBack annonce « activé » ou « désactivé » (CDC 20). */
    toggle: Boolean = false,
    onClick: () -> Unit,
) {
    val fond = if (checked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surfaceContainerHigh
    val encre = if (checked) FindayTheme.colors.callBackground else MaterialTheme.colorScheme.onSurface
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(96.dp).alpha(if (enabled) 1f else 0.38f),
    ) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            shape = CircleShape,
            color = fond,
            contentColor = encre,
            modifier = Modifier.size(64.dp).semantics {
                if (toggle) {
                    role = Role.Switch
                    toggleableState = ToggleableState(checked)
                }
            },
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = label, modifier = Modifier.size(26.dp)) }
        }
        Spacer(Modifier.height(8.dp))
        // Le libellé est déjà porté par le bouton : on évite qu'il soit lu deux fois.
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.clearAndSetSemantics { })
    }
}

@Suppress("DEPRECATION")
@Composable
private fun ControlGrid(
    primary: CallInfo,
    calls: List<CallInfo>,
    audio: CallAudioState?,
    onKeypad: () -> Unit,
    onAudio: () -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val route = audio?.route ?: CallAudioState.ROUTE_EARPIECE
    val masque = audio?.supportedRouteMask ?: 0
    val bluetooth = (masque and CallAudioState.ROUTE_BLUETOOTH) != 0
    val iconeAudio = when (route) {
        CallAudioState.ROUTE_SPEAKER -> Icons.Rounded.VolumeUp
        CallAudioState.ROUTE_BLUETOOTH -> Icons.Rounded.BluetoothAudio
        CallAudioState.ROUTE_WIRED_HEADSET -> Icons.Rounded.Headset
        else -> if (bluetooth) Icons.Rounded.PhoneInTalk else Icons.Rounded.VolumeUp
    }
    val muet = audio?.isMuted == true
    val plusieurs = calls.count { !it.isRinging } > 1

    Column(modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ControlTile(if (muet) Icons.Rounded.MicOff else Icons.Rounded.Mic, stringResource(R.string.call_mute), muet, toggle = true) {
                CallManager.setMuted(!muet)
            }
            ControlTile(Icons.Rounded.Dialpad, stringResource(R.string.call_keypad), false, onClick = onKeypad)
            ControlTile(
                iconeAudio,
                stringResource(if (bluetooth) R.string.call_audio else R.string.call_speaker),
                // Sans Bluetooth, la case est l'interrupteur du haut-parleur : avec un casque filaire branché,
                // elle s'affichait active (et TalkBack disait « activé ») alors que le son sortait par le casque.
                if (bluetooth) route != CallAudioState.ROUTE_EARPIECE else route == CallAudioState.ROUTE_SPEAKER,
                toggle = !bluetooth,
            ) {
                // Avec un appareil Bluetooth, trois sorties ou plus : on demande.
                if (bluetooth) onAudio()
                else CallManager.setRoute(if (route == CallAudioState.ROUTE_SPEAKER) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ControlTile(Icons.Rounded.Pause, stringResource(R.string.call_hold), primary.isHolding, enabled = primary.canHold, toggle = true) {
                CallManager.toggleHold(primary)
            }
            ControlTile(Icons.Rounded.AddIcCall, stringResource(R.string.call_add), false, enabled = !plusieurs, onClick = onAdd)
            if (plusieurs && !primary.canMerge) {
                ControlTile(Icons.Rounded.SwapCalls, stringResource(R.string.call_swap), false) { CallManager.swap() }
            } else {
                ControlTile(Icons.Rounded.CallMerge, stringResource(R.string.call_merge), false, enabled = primary.canMerge) {
                    CallManager.merge(primary)
                }
            }
        }
    }
}

private val touchesDtmf = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#")

/** Clavier DTMF superposé : la tonalité dure tant que la touche est appuyée. */
@Composable
private fun DtmfKeypad(primary: CallInfo, onClose: () -> Unit) {
    var saisie by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxWidth().background(FindayTheme.colors.callBackground).padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            saisie.takeLast(18),
            style = MaterialTheme.typography.headlineMedium,
            maxLines = 1,
            modifier = Modifier.heightIn(min = 44.dp),
        )
        touchesDtmf.chunked(3).forEach { ligne ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ligne.forEach { k ->
                    Box(
                        Modifier
                            .size(68.dp)
                            .padding(4.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                            .pointerInput(k) {
                                detectTapGestures(onPress = {
                                    saisie += k
                                    CallManager.playDtmf(primary, k[0])
                                    tryAwaitRelease()
                                    CallManager.stopDtmf(primary)
                                })
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(k, fontSize = 26.sp, fontWeight = FontWeight.Normal)
                    }
                }
            }
        }
        TextButton(onClick = onClose) {
            Icon(Icons.Rounded.KeyboardArrowDown, null)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.call_hide_keypad))
        }
    }
}

/** Choix de la sortie audio : combiné, haut-parleur, écouteurs, Bluetooth (CDC 4 bis). */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
@Composable
private fun AudioRouteDialog(audio: CallAudioState?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val masque = audio?.supportedRouteMask ?: (CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER)
    val route = audio?.route ?: CallAudioState.ROUTE_EARPIECE
    val nomsBluetooth = Build.VERSION.SDK_INT < 31 || Perms.granted(context, Perms.BLUETOOTH)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.call_audio)) },
        text = {
            Column {
                @Composable
                fun ligne(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = selected, role = Role.RadioButton) { onClick(); onDismiss() }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(16.dp))
                        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        if (selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
                if ((masque and CallAudioState.ROUTE_EARPIECE) != 0) {
                    ligne(Icons.Rounded.PhoneInTalk, stringResource(R.string.call_audio_earpiece), route == CallAudioState.ROUTE_EARPIECE) {
                        CallManager.setRoute(CallAudioState.ROUTE_EARPIECE)
                    }
                }
                if ((masque and CallAudioState.ROUTE_WIRED_HEADSET) != 0) {
                    ligne(Icons.Rounded.Headset, stringResource(R.string.call_audio_wired), route == CallAudioState.ROUTE_WIRED_HEADSET) {
                        CallManager.setRoute(CallAudioState.ROUTE_WIRED_HEADSET)
                    }
                }
                ligne(Icons.Rounded.VolumeUp, stringResource(R.string.call_audio_speaker), route == CallAudioState.ROUTE_SPEAKER) {
                    CallManager.setRoute(CallAudioState.ROUTE_SPEAKER)
                }
                if ((masque and CallAudioState.ROUTE_BLUETOOTH) != 0) {
                    val appareils = if (Build.VERSION.SDK_INT >= 28) audio?.supportedBluetoothDevices.orEmpty().toList() else emptyList()
                    if (appareils.isEmpty() || !nomsBluetooth) {
                        ligne(Icons.Rounded.BluetoothAudio, stringResource(R.string.call_audio_bluetooth), route == CallAudioState.ROUTE_BLUETOOTH) {
                            CallManager.setRoute(CallAudioState.ROUTE_BLUETOOTH)
                        }
                    } else {
                        val actif = if (Build.VERSION.SDK_INT >= 28) audio?.activeBluetoothDevice else null
                        appareils.forEach { d ->
                            val nom = runCatching { d.name }.getOrNull() ?: context.getString(R.string.call_audio_bluetooth)
                            ligne(Icons.Rounded.BluetoothAudio, nom, route == CallAudioState.ROUTE_BLUETOOTH && actif?.address == d.address) {
                                CallManager.requestBluetooth(d)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) } },
    )
}

/** Résumé de fin d'appel, affiché trois secondes (CDC 4 bis). */
@Composable
private fun EndedSummary(ended: EndedCall, onFinish: () -> Unit) {
    val context = LocalContext.current
    val appeler = rememberCallLauncher()
    val contact = rememberContactFor(ended.number.takeIf { !ended.isHidden })
    val titre = when {
        ended.isHidden -> stringResource(R.string.common_private_number)
        contact != null -> contact.name
        else -> PhoneNumbers.pretty(ended.number)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(56.dp))
        Text(stringResource(R.string.call_ended), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Avatar(contact?.name, cleAvatar(ended.number, contact?.name), contact?.photoUri, size = 96.dp)
        Spacer(Modifier.height(18.dp))
        Text(titre, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        if (ended.durationSeconds > 0) {
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.call_duration, Dates.duration(ended.durationSeconds)),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.weight(1f))
        if (!ended.isHidden && PhoneNumbers.isDialable(ended.number)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                RoundAction(Icons.Rounded.Call, stringResource(R.string.call_callback), FindayTheme.colors.callAccept, FindayTheme.colors.onColorFill, size = 60.dp) {
                    appeler(ended.number)
                }
                RoundAction(Icons.Rounded.Sms, stringResource(R.string.common_message), MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface, size = 60.dp) {
                    context.startActivity(
                        Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", ended.number, null))
                            .setClass(context, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                    onFinish()
                }
                if (contact == null) {
                    RoundAction(Icons.Rounded.PersonAdd, stringResource(R.string.common_add_contact), MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface, size = 60.dp) {
                        runCatching { context.startActivity(Actions.addToContactsIntent(ended.number).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        onFinish()
                    }
                }
            }
        }
        Spacer(Modifier.height(56.dp))
    }
}
