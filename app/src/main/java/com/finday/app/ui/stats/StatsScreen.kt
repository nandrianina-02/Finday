package com.finday.app.ui.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.finday.app.R
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.Avatar
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.ui.navigation.LocalNavigator

/**
 * Statistiques locales (CDC 21, V2) : temps d'appel, appels manqués, SMS,
 * interlocuteurs les plus fréquents et activité par jour ou par mois.
 * Calculées sur le téléphone, jamais envoyées.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val haptics = rememberHaptics()
    var choix by rememberSaveable { mutableStateOf(StatsPeriod.WEEK) }
    val stats by produceState<Stats?>(null, choix) {
        value = null
        value = StatsData.compute(context, choix)
    }

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.stats_title), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
    ) { padding ->
        SheetBox(Modifier.padding(padding).padding(bottom = 6.dp).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item(key = "periodes") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(StatsPeriod.entries.toList()) { p ->
                            FilterChip(
                                selected = p == choix,
                                onClick = { haptics.tap(); choix = p },
                                label = { Text(stringResource(p.label)) },
                                leadingIcon = if (p == choix) {
                                    { Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
                val s = stats
                if (s == null) {
                    item(key = "charge") {
                        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { FindayLoader() }
                    }
                } else {
                    item(key = "chiffres") {
                        Column(Modifier.revealOnScroll()) {
                            // Une source illisible n'affiche pas de compteurs à zéro : la note dit pourquoi (CDC 22).
                            if (s.appelsLus) {
                                Chiffre(stringResource(R.string.stats_incoming_time), Dates.duration(s.incomingSeconds))
                                Chiffre(stringResource(R.string.stats_outgoing_time), Dates.duration(s.outgoingSeconds))
                                Chiffre(stringResource(R.string.stats_calls), s.callsCount.toString())
                                Chiffre(stringResource(R.string.stats_missed), s.missed.toString(), alerte = s.missed > 0)
                            }
                            if (s.smsLus) {
                                Chiffre(stringResource(R.string.stats_sms_sent), s.smsSent.toString())
                                Chiffre(stringResource(R.string.stats_sms_received), s.smsReceived.toString())
                            }
                            if (!s.appelsLus) SourceIndisponible(stringResource(R.string.set_stats_calls_unavailable))
                            if (!s.smsLus) SourceIndisponible(stringResource(R.string.set_stats_sms_unavailable))
                        }
                    }
                    item(key = "graphique") {
                        Column(Modifier.revealOnScroll()) {
                            SectionHeader(stringResource(R.string.stats_activity))
                            Graphique(s.bars, choix)
                        }
                    }
                    if (s.topCalled.isNotEmpty()) {
                        item(key = "top-appels") { SectionHeader(stringResource(R.string.stats_top_called)) }
                        items(s.topCalled, key = { "a" + it.key }) { p ->
                            Personne(p, stringResource(R.string.stats_calls_count, p.count), Modifier.revealOnScroll())
                        }
                    }
                    if (s.topWritten.isNotEmpty()) {
                        item(key = "top-sms") { SectionHeader(stringResource(R.string.stats_top_written)) }
                        items(s.topWritten, key = { "s" + it.key }) { p ->
                            Personne(p, stringResource(R.string.stats_sms_count, p.count), Modifier.revealOnScroll())
                        }
                    }
                }
            }
        }
    }
}

/** Source que Finday ne peut pas lire : dite en clair, comme la note du carnet mobile money. */
@Composable
private fun SourceIndisponible(texte: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Outlined.Info, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Text(texte, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Chiffre(label: String, valeur: String, alerte: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(
            valeur,
            style = MaterialTheme.typography.titleMedium,
            color = if (alerte) FindayTheme.colors.missed else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Barres empilées : appels (accent) et SMS (couleur secondaire) par jour ou
 * par mois. Elles montent en 300 ms à chaque changement de période.
 */
@Composable
private fun Graphique(barres: List<StatsBar>, periode: StatsPeriod) {
    val appels = MaterialTheme.colorScheme.primary
    val sms = MaterialTheme.colorScheme.tertiary
    val grille = FindayTheme.colors.divider
    val maxi = (barres.maxOfOrNull { it.calls + it.sms } ?: 0).coerceAtLeast(1)
    val progres = remember { Animatable(0f) }
    LaunchedEffect(barres) {
        progres.snapTo(0f)
        progres.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
    }
    val description = stringResource(R.string.stats_chart_description, barres.sumOf { it.calls }, barres.sumOf { it.sms })
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(140.dp)
                .semantics { contentDescription = description },
        ) {
            val n = barres.size.coerceAtLeast(1)
            val pas = size.width / n
            val largeur = (pas * 0.6f).coerceAtMost(28.dp.toPx())
            drawLine(grille, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            barres.forEachIndexed { i, b ->
                val x = i * pas + (pas - largeur) / 2
                val hAppels = size.height * (b.calls.toFloat() / maxi) * progres.value
                val hSms = size.height * (b.sms.toFloat() / maxi) * progres.value
                val rayon = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                if (hSms > 0f) {
                    drawRoundRect(sms, topLeft = Offset(x, size.height - hAppels - hSms), size = Size(largeur, hSms), cornerRadius = rayon)
                }
                if (hAppels > 0f) {
                    drawRoundRect(appels, topLeft = Offset(x, size.height - hAppels), size = Size(largeur, hAppels), cornerRadius = rayon)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        // Libellés d'axe allégés : le premier, le dernier et, sur 30 jours, un sur cinq.
        Row(Modifier.fillMaxWidth()) {
            barres.forEachIndexed { i, b ->
                val visible = periode != StatsPeriod.MONTH || i % 5 == 0 || i == barres.lastIndex
                Text(
                    if (visible) b.label else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pastille(appels)
            Text(stringResource(R.string.stats_legend_calls), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.width(16.dp))
            Pastille(sms)
            Text(stringResource(R.string.stats_legend_sms), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Pastille(c: Color) {
    Box(Modifier.padding(end = 6.dp).size(10.dp).background(c, CircleShape))
}

@Composable
private fun Personne(p: StatsPerson, detail: String, modifier: Modifier) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(p.name, p.number, p.photoUri, size = 40.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(p.name ?: PhoneNumbers.pretty(p.number), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ListDivider(inset = true)
    }
}
