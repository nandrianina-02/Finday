package com.finday.app.ui.calls

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.db.RechargeJournal
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.EmptyState
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.ListDivider
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SheetBox
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.ui.revealOnScroll
import com.finday.app.core.util.Dates
import com.finday.app.core.util.Operator
import com.finday.app.data.recharge.IssueRecharge
import com.finday.app.data.recharge.TypeRecharge
import com.finday.app.ui.navigation.LocalNavigator
import kotlinx.coroutines.launch

/** Ligne de la liste : séparateur de journée ou recharge. */
private sealed interface LigneHistorique {
    val cle: String

    data class Jour(val libelle: String, override val cle: String) : LigneHistorique
    data class Recharge(val r: RechargeJournal) : LigneHistorique {
        override val cle: String get() = "r${r.id}"
    }
}

/**
 * Historique des recharges faites depuis Finday, par journée : opérateur, ce
 * qui a été rechargé, heure et réponse de l'opérateur. Le code de la carte n'y
 * figure jamais (CDC 17). Toucher une ligne déplie la réponse entière.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoriqueRechargesScreen() {
    val context = LocalContext.current
    val c = context.app
    val nav = LocalNavigator.current
    val haptics = rememberHaptics()
    val recharges by remember { c.db.recharges().observeTout() }.collectAsStateWithLifecycle(null)
    var ouverte by remember { mutableStateOf<Long?>(null) }
    var confirmeEffacement by remember { mutableStateOf(false) }
    val aujourdhui = stringResource(R.string.common_today)
    val hier = stringResource(R.string.common_yesterday)

    val lignes = remember(recharges, aujourdhui, hier) {
        recharges?.let { liste ->
            buildList {
                var jour: java.time.LocalDate? = null
                for (r in liste) {
                    val d = Dates.dayOf(r.date)
                    if (d != jour) {
                        jour = d
                        add(LigneHistorique.Jour(Dates.day(r.date, today = aujourdhui, yesterday = hier), "j$d"))
                    }
                    add(LigneHistorique.Recharge(r))
                }
            }
        }
    }

    Scaffold(
        containerColor = FindayTheme.colors.frame,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.recharge_historique_titre), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back)) }
                },
                actions = {
                    if (!recharges.isNullOrEmpty()) {
                        IconButton(onClick = { confirmeEffacement = true }) {
                            Icon(Icons.Rounded.DeleteSweep, stringResource(R.string.recharge_historique_effacer))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = FindayTheme.colors.frame),
            )
        },
    ) { padding ->
        SheetBox(Modifier.padding(padding).padding(bottom = 6.dp).fillMaxSize()) {
            when {
                lignes == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { FindayLoader() }
                lignes.isEmpty() -> EmptyState(
                    icon = Icons.Rounded.History,
                    title = stringResource(R.string.recharge_historique_vide_titre),
                    text = stringResource(R.string.recharge_historique_vide_texte),
                )
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(lignes, key = { it.cle }) { ligne ->
                        when (ligne) {
                            is LigneHistorique.Jour -> SectionHeader(ligne.libelle, Modifier.animateItem())
                            is LigneHistorique.Recharge -> LigneRecharge(
                                r = ligne.r,
                                ouverte = ouverte == ligne.r.id,
                                onToggle = {
                                    haptics.tap()
                                    ouverte = if (ouverte == ligne.r.id) null else ligne.r.id
                                },
                                modifier = Modifier.animateItem().revealOnScroll(),
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmeEffacement) {
        ConfirmDialog(
            title = stringResource(R.string.recharge_historique_effacer_titre),
            text = stringResource(R.string.recharge_historique_effacer_texte),
            confirmLabel = stringResource(R.string.recharge_historique_effacer),
            onConfirm = {
                confirmeEffacement = false
                haptics.reject()
                c.scope.launch { runCatching { c.db.recharges().toutEffacer() } }
            },
            onDismiss = { confirmeEffacement = false },
        )
    }
}

@Composable
private fun LigneRecharge(r: RechargeJournal, ouverte: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val type = runCatching { TypeRecharge.valueOf(r.type) }.getOrDefault(TypeRecharge.CREDIT)
    val operateur = runCatching { Operator.valueOf(r.operateur).label }.getOrDefault(r.operateur)
    val icone = when (type) {
        TypeRecharge.CREDIT -> Icons.Rounded.AccountBalanceWallet
        TypeRecharge.APPELS -> Icons.Rounded.Call
        TypeRecharge.INTERNET -> Icons.Rounded.Language
        TypeRecharge.OFFRE -> Icons.Rounded.LocalOffer
    }
    val quoi = when (type) {
        TypeRecharge.CREDIT -> stringResource(R.string.recharge_airtel_credit)
        TypeRecharge.APPELS -> stringResource(R.string.recharge_airtel_appels)
        TypeRecharge.INTERNET -> stringResource(R.string.recharge_airtel_internet)
        TypeRecharge.OFFRE -> stringResource(R.string.recharge_historique_offre, r.offre)
    }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(icone, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp).size(22.dp))
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$operateur · $quoi",
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        Dates.time(r.date),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Seule l'issue est gardée, jamais le texte de la réponse (CDC 17).
                val issue = when (IssueRecharge.normaliser(r.reponse)) {
                    IssueRecharge.REUSSIE -> stringResource(R.string.donnees_recharge_reussie)
                    IssueRecharge.REFUSEE -> stringResource(R.string.donnees_recharge_refusee)
                    IssueRecharge.RECUE -> stringResource(R.string.donnees_recharge_recue)
                    else -> stringResource(R.string.recharge_historique_sans_reponse)
                }
                Text(
                    issue,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (ouverte) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        ListDivider()
    }
}
