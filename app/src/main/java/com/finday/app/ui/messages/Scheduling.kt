package com.finday.app.ui.messages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FullScreenLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.schedule.Scheduled
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Libellé lisible d'une heure programmée : « Aujourd'hui 20:00 », « Demain 08:00 », « lun. 14:30 ». */
@Composable
internal fun scheduleLabel(at: Long): String = libelleProgramme(
    at,
    aujourdhui = stringResource(R.string.common_today),
    hier = stringResource(R.string.common_yesterday),
    demain = stringResource(R.string.msg_schedule_tomorrow),
)

/**
 * Même libellé hors composition (avis de confirmation) : la confirmation et la bulle du
 * message programmé doivent nommer le jour de la même façon, « Demain » compris.
 */
internal fun libelleProgramme(at: Long, aujourdhui: String, hier: String, demain: String): String {
    val libelleJour = if (Dates.dayOf(at) == LocalDate.now().plusDays(1)) demain else Dates.day(at, today = aujourdhui, yesterday = hier)
    return "$libelleJour, ${Dates.time(at)}"
}

private fun aLHeure(jour: LocalDate, heure: Int, minute: Int = 0): Long =
    LocalDateTime.of(jour, LocalTime.of(heure, minute)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/**
 * Choix de l'heure d'envoi : propositions courantes en un toucher, ou date et
 * heure précises. Si Android refuse l'heure exacte, on le dit avant de
 * programmer, avec le moyen de l'autoriser.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleSheet(onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val c = context.app
    val haptics = rememberHaptics()
    var calendrier by remember { mutableStateOf(false) }
    var horloge by remember { mutableStateOf<Long?>(null) }
    var enAttente by remember { mutableLongStateOf(0L) }
    val reglage = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (enAttente > 0) {
            onPick(enAttente)
            enAttente = 0L
        }
    }

    fun choisir(at: Long) {
        haptics.confirm()
        if (c.scheduled.canBeExact()) onPick(at) else enAttente = at
    }

    val maintenant = LocalDateTime.now()
    val aujourdhui = maintenant.toLocalDate()
    val propositions = buildList<Triple<ImageVector, String, Long>> {
        val dansUneHeure = System.currentTimeMillis() + 60 * 60 * 1000L
        add(Triple(Icons.Outlined.Schedule, stringResource(R.string.msg_schedule_in_hour), dansUneHeure))
        if (maintenant.hour < 19) add(Triple(Icons.Outlined.Bedtime, stringResource(R.string.msg_schedule_tonight), aLHeure(aujourdhui, 20)))
        add(Triple(Icons.Outlined.WbTwilight, stringResource(R.string.msg_schedule_tomorrow_morning), aLHeure(aujourdhui.plusDays(1), 8)))
        add(Triple(Icons.Outlined.WbSunny, stringResource(R.string.msg_schedule_tomorrow_noon), aLHeure(aujourdhui.plusDays(1), 13)))
    }

    if (enAttente == 0L && !calendrier && horloge == null) {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
                Text(
                    stringResource(R.string.msg_schedule_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
                )
                propositions.forEach { (icone, libelle, at) ->
                    LigneChoix(icone, libelle, scheduleLabel(at)) { choisir(at) }
                }
                LigneChoix(Icons.Outlined.CalendarMonth, stringResource(R.string.msg_schedule_custom), null) {
                    haptics.tap()
                    calendrier = true
                }
            }
        }
    }

    if (calendrier) {
        val debutJour = aujourdhui.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val etat = rememberDatePickerState(
            initialSelectedDateMillis = debutJour,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= debutJour
            },
        )
        DatePickerDialog(
            onDismissRequest = { calendrier = false; onDismiss() },
            confirmButton = {
                TextButton(onClick = {
                    calendrier = false
                    horloge = etat.selectedDateMillis ?: debutJour
                }) { Text(stringResource(R.string.common_ok)) }
            },
            dismissButton = { TextButton(onClick = { calendrier = false; onDismiss() }) { Text(stringResource(R.string.common_cancel)) } },
        ) { DatePicker(state = etat) }
    }

    horloge?.let { jourUtc ->
        val heure = rememberTimePickerState(initialHour = (maintenant.hour + 1) % 24, initialMinute = 0, is24Hour = true)
        AlertDialog(
            onDismissRequest = { horloge = null; onDismiss() },
            title = { Text(stringResource(R.string.msg_schedule_time)) },
            text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state = heure) } },
            confirmButton = {
                TextButton(onClick = {
                    val jour = java.time.Instant.ofEpochMilli(jourUtc).atZone(ZoneOffset.UTC).toLocalDate()
                    val at = aLHeure(jour, heure.hour, heure.minute)
                    horloge = null
                    // Une heure déjà passée partirait aussitôt : on la refuse discrètement en la décalant d'une minute.
                    choisir(maxOf(at, System.currentTimeMillis() + 60_000L))
                }) { Text(stringResource(R.string.msg_schedule)) }
            },
            dismissButton = { TextButton(onClick = { horloge = null; onDismiss() }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }

    if (enAttente > 0L) {
        AlertDialog(
            onDismissRequest = { enAttente = 0L; onDismiss() },
            title = { Text(stringResource(R.string.msg_schedule_exact_title)) },
            text = { Text(stringResource(R.string.msg_schedule_exact_text)) },
            confirmButton = {
                TextButton(onClick = {
                    val i = c.scheduled.exactAlarmSettingsIntent()
                    if (i != null) runCatching { reglage.launch(i) }.onFailure { onPick(enAttente); enAttente = 0L }
                    else { onPick(enAttente); enAttente = 0L }
                }) { Text(stringResource(R.string.msg_schedule_exact_allow)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    onPick(enAttente)
                    enAttente = 0L
                }) { Text(stringResource(R.string.msg_schedule_exact_anyway)) }
            },
        )
    }
}

@Composable
private fun LigneChoix(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Message programmé dans la discussion : bulle sortante à contour, au-dessus
 * de la saisie, avec son heure. Toucher ouvre les actions.
 */
@Composable
internal fun ScheduledBubble(
    s: Scheduled,
    onSendNow: () -> Unit,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
) {
    val haptics = rememberHaptics()
    var menu by remember { mutableStateOf(false) }
    val forme = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)
    val couleur = if (s.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp), horizontalArrangement = Arrangement.End) {
        Box {
            Column(
                Modifier
                    .widthIn(max = 300.dp)
                    .border(1.dp, couleur.copy(alpha = 0.6f), forme)
                    .clickable { haptics.tap(); menu = true }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.End,
            ) {
                Text(s.text, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Icon(if (s.failed) Icons.Rounded.ErrorOutline else Icons.Rounded.Schedule, null, tint = couleur, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (s.failed) stringResource(R.string.msg_scheduled_failed_short) else stringResource(R.string.msg_scheduled_for, scheduleLabel(s.at)),
                        style = MaterialTheme.typography.labelSmall,
                        color = couleur,
                    )
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_scheduled_send_now)) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Send, null) },
                    onClick = { menu = false; haptics.confirm(); onSendNow() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_scheduled_edit)) },
                    leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                    onClick = { menu = false; onEdit() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.msg_scheduled_cancel)) },
                    leadingIcon = { Icon(Icons.Outlined.Close, null) },
                    onClick = { menu = false; haptics.reject(); onCancel() },
                )
            }
        }
    }
}

/** Tous les messages programmés, depuis le menu de l'onglet Messages. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduledScreen() {
    val context = LocalContext.current
    val c = context.app
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val liste by remember { c.scheduled.observe() }.collectAsStateWithLifecycle(null)
    val index by c.contacts.index.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.msg_scheduled_title), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
    ) { padding ->
        SheetBox(Modifier.padding(padding).padding(bottom = 6.dp).fillMaxSize()) {
            val l = liste
            if (l == null) {
                FullScreenLoader()
            } else if (l.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Outlined.Schedule,
                        title = stringResource(R.string.msg_scheduled_empty_title),
                        text = stringResource(R.string.msg_scheduled_empty_text),
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(l, key = { it.id }) { s ->
                        val nom = s.addresses.joinToString(", ") { a -> index.find(a)?.name ?: PhoneNumbers.pretty(a) }
                        Column(Modifier.animateItem().revealOnScroll()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        haptics.tap()
                                        // Programmé sans fil SMS (rôle absent à ce moment-là) : « conversation/0 »
                                        // s'ouvrait vide. On repart du destinataire, dont le fil est retrouvé s'il existe.
                                        when {
                                            s.threadId > 0 -> nav.conversation(s.threadId)
                                            s.addresses.size == 1 -> nav.conversationWith(s.addresses.first())
                                            s.addresses.isNotEmpty() -> nav.compose(to = s.addresses.joinToString(","))
                                            else -> Unit
                                        }
                                    }
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(nom, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        s.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        if (s.failed) stringResource(R.string.msg_scheduled_failed_short) else stringResource(R.string.msg_scheduled_for, scheduleLabel(s.at)),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (s.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    )
                                }
                                IconButton(onClick = { haptics.confirm(); scope.launch { c.scheduled.sendNow(s.id) } }) {
                                    Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.msg_scheduled_send_now))
                                }
                                IconButton(onClick = { haptics.reject(); scope.launch { c.scheduled.cancel(s.id) } }) {
                                    Icon(Icons.Outlined.Close, stringResource(R.string.msg_scheduled_cancel))
                                }
                            }
                            ListDivider()
                        }
                    }
                }
            }
        }
    }
}

