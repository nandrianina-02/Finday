package com.finday.app.ui.contacts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.finday.app.R
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.birthdays.BirthDate
import com.finday.app.data.birthdays.Birthday
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Date lisible : « 12 mai 1990 », ou « 12 mai » sans année. */
internal fun formatBirthday(bd: BirthDate, locale: Locale): String {
    val annee = bd.year ?: 2000
    val d = LocalDate.of(annee, bd.month, if (bd.month == 2 && bd.day == 29 && bd.year == null) 29 else bd.day)
    return d.format(DateTimeFormatter.ofPattern(if (bd.year != null) "d MMMM yyyy" else "d MMMM", locale))
}

/** « Aujourd'hui », « Demain », « Dans 5 jours ». */
@Composable
internal fun birthdayWhen(days: Int): String = when (days) {
    0 -> stringResource(R.string.common_today)
    1 -> stringResource(R.string.contact_birthday_tomorrow)
    else -> pluralStringResource(R.plurals.contact_birthday_in_days, days, days)
}

/**
 * Section « Anniversaires à venir » en tête de l'onglet Contacts : les
 * 30 prochains jours, du plus proche au plus lointain.
 */
@Composable
internal fun UpcomingBirthdays(list: List<Birthday>, onOpen: (Birthday) -> Unit) {
    val haptics = rememberHaptics()
    val aujourdhui = LocalDate.now()
    Column {
        SectionHeader(stringResource(R.string.contact_birthdays_upcoming))
        list.forEach { b ->
            val jours = b.date.daysUntil(aujourdhui)
            val age = b.date.ageAtNext(aujourdhui)
            val quand = birthdayWhen(jours)
            Row(
                Modifier
                    .fillMaxWidth()
                    .revealOnScroll()
                    .clickable(onClickLabel = stringResource(R.string.a11y_open)) {
                        haptics.tap()
                        onOpen(b)
                    }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(b.name, b.number?.let { PhoneNumbers.key(it) }?.takeIf { it.isNotEmpty() } ?: b.name, b.photoUri, size = 40.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(b.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (age != null) stringResource(R.string.contact_birthday_when_age, quand, age) else quand,
                        style = MaterialTheme.typography.bodyMedium,
                        // Le jour même ressort en couleur d'accent.
                        color = if (jours == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Champ de l'éditeur : la date choisie, toucher pour la changer, croix pour l'effacer. */
@Composable
internal fun BirthdayField(value: String, onOpen: () -> Unit, onClear: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val date = BirthDate.parse(value)
    OutlinedCard(shape = RoundedCornerShape(4.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(onClick = onOpen)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(
                    stringResource(R.string.contact_birthday),
                    style = if (date == null) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (date != null) Text(formatBirthday(date, locale), style = MaterialTheme.typography.bodyLarge)
            }
            if (date != null) {
                IconButton(onClick = onClear) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.contact_birthday_clear))
                }
            }
        }
    }
}

/**
 * Choix de la date d'anniversaire. L'année est facultative : beaucoup ne
 * la connaissent pas, et Android sait stocker une date sans année.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BirthdayPicker(initial: BirthDate?, onPick: (BirthDate) -> Unit, onDismiss: () -> Unit) {
    val depart = initial?.let {
        LocalDate.of(it.year ?: 2000, it.month, it.day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val etat = rememberDatePickerState(initialSelectedDateMillis = depart, yearRange = 1900..LocalDate.now().year)
    var sansAnnee by remember { mutableStateOf(initial != null && initial.year == null) }
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = etat.selectedDateMillis != null,
                onClick = {
                    val ms = etat.selectedDateMillis ?: return@TextButton
                    val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                    onPick(BirthDate(d.monthValue, d.dayOfMonth, if (sansAnnee) null else d.year))
                    onDismiss()
                },
            ) { Text(stringResource(R.string.common_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    ) {
        Column {
            DatePicker(state = etat)
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = sansAnnee, role = Role.Checkbox, onValueChange = { sansAnnee = it })
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = sansAnnee, onCheckedChange = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.contact_birthday_no_year), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
