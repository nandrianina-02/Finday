package com.finday.app.ui.calls

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material.icons.rounded.AlarmOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.finday.app.R
import com.finday.app.core.db.CallReminder
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

private fun aLHeure(jour: LocalDate, heure: Int, minute: Int = 0): Long =
    LocalDateTime.of(jour, LocalTime.of(heure, minute)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** Libellé court d'une heure de rappel : « Aujourd'hui, 19:00 », « Demain, 08:00 ». */
@Composable
internal fun reminderLabel(at: Long): String {
    val d = Dates.dayOf(at)
    val jour = if (d == LocalDate.now().plusDays(1)) {
        stringResource(R.string.call_remind_tomorrow)
    } else {
        Dates.day(at, today = stringResource(R.string.common_today), yesterday = stringResource(R.string.common_yesterday))
    }
    return "$jour, ${Dates.time(at)}"
}

/**
 * Choix de l'heure d'un rappel « Me rappeler de rappeler » : propositions
 * courantes en un toucher, ou date et heure précises.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CallReminderSheet(name: String, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val haptics = rememberHaptics()
    var calendrier by remember { mutableStateOf(false) }
    var horloge by remember { mutableStateOf<Long?>(null) }
    val maintenant = LocalDateTime.now()
    val aujourdhui = maintenant.toLocalDate()

    fun choisir(at: Long) {
        haptics.confirm()
        onPick(at)
    }

    val propositions = buildList<Triple<ImageVector, String, Long>> {
        add(Triple(Icons.Outlined.Schedule, stringResource(R.string.call_remind_in_hour), System.currentTimeMillis() + 60 * 60 * 1000L))
        if (maintenant.hour < 18) add(Triple(Icons.Outlined.Bedtime, stringResource(R.string.call_remind_tonight), aLHeure(aujourdhui, 19)))
        add(Triple(Icons.Outlined.WbTwilight, stringResource(R.string.call_remind_tomorrow_morning), aLHeure(aujourdhui.plusDays(1), 8)))
    }

    if (!calendrier && horloge == null) {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
                Text(
                    stringResource(R.string.call_remind_title, name),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
                )
                propositions.forEach { (icone, libelle, at) ->
                    Choix(icone, libelle, reminderLabel(at)) { choisir(at) }
                }
                Choix(Icons.Outlined.CalendarMonth, stringResource(R.string.call_remind_custom), null) {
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
            title = { Text(stringResource(R.string.call_remind_time)) },
            text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state = heure) } },
            confirmButton = {
                TextButton(onClick = {
                    val jour = Instant.ofEpochMilli(jourUtc).atZone(ZoneOffset.UTC).toLocalDate()
                    horloge = null
                    // Une heure déjà passée déclencherait le rappel aussitôt : on le décale d'une minute.
                    choisir(maxOf(aLHeure(jour, heure.hour, heure.minute), System.currentTimeMillis() + 60_000L))
                }) { Text(stringResource(R.string.call_remind_confirm)) }
            },
            dismissButton = { TextButton(onClick = { horloge = null; onDismiss() }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun Choix(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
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

/** Rappel en cours, en tête du journal d'appels : nom, heure, annulation. */
@Composable
internal fun ReminderRow(r: CallReminder, name: String?, modifier: Modifier, onCancel: () -> Unit) {
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.AlarmOn, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.call_reminder_row, name ?: PhoneNumbers.pretty(r.number)),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(reminderLabel(r.at), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onCancel) {
                Icon(Icons.Outlined.Close, stringResource(R.string.call_reminder_cancel), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ListDivider(inset = true)
    }
}
