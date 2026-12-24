package com.finday.app.ui.money

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.finday.app.R
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Roles
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.PermissionRequest
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.rememberAccesParRole
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.util.Dates
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.money.MoneyDirection
import com.finday.app.data.money.MoneyRepository
import com.finday.app.data.money.MoneyService
import com.finday.app.data.money.MoneySummary
import com.finday.app.data.money.MoneyTx
import com.finday.app.ui.navigation.LocalNavigator
import java.text.NumberFormat

/** « 20 000 Ar », avec les centimes seulement s'il y en a. */
internal fun ariary(v: Double): String {
    val f = NumberFormat.getNumberInstance().apply {
        maximumFractionDigits = 2
        minimumFractionDigits = 0
    }
    return f.format(v) + " Ar"
}

private sealed interface Ligne {
    val key: String
    data class Jour(val label: String, override val key: String) : Ligne
    data class Operation(val tx: MoneyTx) : Ligne {
        override val key: String get() = "t" + tx.smsId
    }
}

/**
 * Carnet mobile money : soldes, totaux du mois et opérations, calculés sur le
 * téléphone à partir des SMS de MVola, Orange Money et Airtel Money. Aucune
 * donnée n'est envoyée ; le carnet peut être incomplet (SMS supprimés,
 * formulations inconnues), et l'écran le dit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoneyScreen() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val haptics = rememberHaptics()
    // Lecture des SMS : seulement avec le rôle SMS par défaut, sinon le rôle est proposé (règle Google Play).
    val acces = rememberAccesParRole(Roles.SMS, Perms.SMS_READ)
    val perm = acces.etat
    val depot = remember { MoneyRepository(context) }
    val operations by produceState<List<MoneyTx>?>(null, perm.granted) {
        value = if (perm.granted) depot.load() else emptyList()
    }
    var choix by rememberSaveable { mutableStateOf<String?>(null) }
    val service = MoneyService.entries.firstOrNull { it.name == choix }
    val filtrees = remember(operations, service) { operations.orEmpty().filter { service == null || it.service == service } }
    val resumes = remember(operations) { MoneyRepository.summarize(operations.orEmpty()) }
    val presents = resumes.map { it.service }
    val aujourdhui = stringResource(R.string.common_today)
    val hier = stringResource(R.string.common_yesterday)
    val lignes = remember(filtrees, aujourdhui, hier) {
        buildList<Ligne> {
            var jour: java.time.LocalDate? = null
            filtrees.filter { it.amount != null }.forEach { t ->
                val d = Dates.dayOf(t.date)
                if (d != jour) {
                    jour = d
                    add(Ligne.Jour(Dates.day(t.date, today = aujourdhui, yesterday = hier), "j$d"))
                }
                add(Ligne.Operation(t))
            }
        }
    }

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.money_title), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
    ) { padding ->
        SheetBox(Modifier.padding(padding).padding(bottom = 6.dp).fillMaxSize()) {
            when {
                !perm.granted -> PermissionRequest(
                    icon = Icons.Rounded.AccountBalanceWallet,
                    title = stringResource(R.string.perm_sms_title),
                    text = stringResource(if (acces.roleTenu) R.string.money_perm_text else R.string.conf_money_role_texte),
                    state = perm,
                    actionLabel = if (acces.roleTenu) null else stringResource(R.string.role_sms_action),
                )
                operations == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { FindayLoader() }
                resumes.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Rounded.AccountBalanceWallet,
                        title = stringResource(R.string.money_empty_title),
                        text = stringResource(R.string.money_empty_text),
                    )
                }
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (presents.size > 1) {
                        item(key = "puces") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                item {
                                    Puce(stringResource(R.string.money_all), choix == null) { haptics.tap(); choix = null }
                                }
                                items(presents) { s ->
                                    Puce(s.label, choix == s.name) { haptics.tap(); choix = s.name }
                                }
                            }
                        }
                    }
                    resumes.filter { service == null || it.service == service }.forEach { r ->
                        item(key = "resume" + r.service.name) { Resume(r, Modifier.revealOnScroll()) }
                    }
                    item(key = "note") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
                            Icon(Icons.Rounded.Info, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(
                                stringResource(R.string.money_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(lignes, key = { it.key }, contentType = { if (it is Ligne.Jour) 0 else 1 }) { l ->
                        when (l) {
                            is Ligne.Jour -> SectionHeader(l.label, Modifier.animateItem())
                            is Ligne.Operation -> OperationRow(l.tx, Modifier.animateItem().revealOnScroll()) {
                                haptics.tap()
                                if (l.tx.threadId > 0) navigator.conversation(l.tx.threadId)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Puce(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = if (selected) {
            { Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
        } else {
            null
        },
    )
}

/** Solde connu et totaux du mois d'un service, avec une barre entrées / sorties. */
@Composable
private fun Resume(r: MoneySummary, modifier: Modifier) {
    val couleurs = FindayTheme.colors
    val scheme = MaterialTheme.colorScheme
    Column(modifier) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(r.service.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(4.dp))
            val solde = r.lastBalance
            if (solde != null) {
                Text(ariary(solde), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(R.string.money_balance_at, Dates.full(r.lastBalanceAt)),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            } else {
                Text(stringResource(R.string.money_balance_unknown), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.money_this_month), style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Total(stringResource(R.string.money_in), "+" + ariary(r.monthIn), couleurs.success)
                Total(stringResource(R.string.money_out), "−" + ariary(r.monthOut), scheme.onSurface)
                Total(stringResource(R.string.money_fees), ariary(r.monthFees), scheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(10.dp))
            BarreComparaison(r.monthIn, r.monthOut)
        }
        ListDivider()
    }
}

@Composable
private fun Total(label: String, valeur: String, couleur: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(valeur, style = MaterialTheme.typography.titleSmall, color = couleur, maxLines = 1)
    }
}

/** Part des entrées (vert) dans le total entrées + sorties du mois, dessinée en 300 ms. */
@Composable
private fun BarreComparaison(entrees: Double, sorties: Double) {
    val total = entrees + sorties
    if (total <= 0.0) return
    val progres = remember { Animatable(0f) }
    LaunchedEffect(entrees, sorties) {
        progres.snapTo(0f)
        progres.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
    }
    val vert = FindayTheme.colors.success
    val neutre = MaterialTheme.colorScheme.outline
    val part = (entrees / total).toFloat()
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        val l = size.width * progres.value
        val rayon = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(neutre.copy(alpha = 0.35f), topLeft = Offset.Zero, size = Size(l, size.height), cornerRadius = rayon)
        drawRoundRect(vert, topLeft = Offset.Zero, size = Size(l * part, size.height), cornerRadius = rayon)
    }
}

@Composable
private fun OperationRow(t: MoneyTx, modifier: Modifier, onClick: () -> Unit) {
    val couleurs = FindayTheme.colors
    val scheme = MaterialTheme.colorScheme
    val tiers = t.counterpart?.let { PhoneNumbers.pretty(it) }
    val titre = when (t.direction) {
        MoneyDirection.IN -> if (tiers != null) stringResource(R.string.money_received_from, tiers) else stringResource(R.string.money_received)
        MoneyDirection.OUT -> if (tiers != null) stringResource(R.string.money_sent_to, tiers) else stringResource(R.string.money_sent)
        MoneyDirection.UNKNOWN -> stringResource(R.string.money_operation)
    }
    val frais = t.fee?.let { stringResource(R.string.money_fee_value, ariary(it)) }
    val solde = t.balance?.let { stringResource(R.string.money_balance_value, ariary(it)) }
    val details = listOfNotNull(t.service.label, Dates.time(t.date), frais, solde).joinToString(" · ")
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                when (t.direction) {
                    MoneyDirection.IN -> Icons.Rounded.ArrowDownward
                    MoneyDirection.OUT -> Icons.Rounded.ArrowUpward
                    MoneyDirection.UNKNOWN -> Icons.Rounded.SwapVert
                },
                null,
                tint = if (t.direction == MoneyDirection.IN) couleurs.success else scheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(titre, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(details, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(12.dp))
            val montant = t.amount ?: 0.0
            Text(
                when (t.direction) {
                    MoneyDirection.IN -> "+" + ariary(montant)
                    MoneyDirection.OUT -> "−" + ariary(montant)
                    MoneyDirection.UNKNOWN -> ariary(montant)
                },
                style = MaterialTheme.typography.titleSmall,
                color = if (t.direction == MoneyDirection.IN) couleurs.success else scheme.onSurface,
            )
        }
        // Filet aligné sur le texte (20 + 22 + 18 dp) : le retrait standard, pensé pour un
        // avatar, le faisait commencer au milieu du libellé.
        HorizontalDivider(Modifier.padding(start = 60.dp), thickness = 0.6.dp, color = FindayTheme.colors.divider)
    }
}
