package com.finday.app.ui.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.unichat.BlocagesInternet
import com.finday.app.unichat.MotifSignalement
import com.finday.app.unichat.Resultat
import kotlinx.coroutines.launch

/*
 * Bloquer, débloquer et signaler un compte Internet, depuis le menu d'une
 * discussion ou l'historique des appels Internet d'un compte. Le filtrage se
 * fait sur le serveur UniChat (docs/FINDAY.md §13) : ici, seulement les
 * confirmations, la feuille de signalement et le bandeau de la discussion.
 */

internal enum class ActionModeration { BLOQUER, DEBLOQUER, SIGNALER }

/** Quelle confirmation est ouverte, et pour quel compte. */
@Stable
class ModerationInternet internal constructor() {
    internal var action by mutableStateOf<ActionModeration?>(null)
    internal var compteId by mutableStateOf("")
    internal var nom by mutableStateOf("")
    internal var dejaBloque by mutableStateOf(false)

    fun bloquer(compteId: String, nom: String) = ouvrir(ActionModeration.BLOQUER, compteId, nom, false)
    fun debloquer(compteId: String, nom: String) = ouvrir(ActionModeration.DEBLOQUER, compteId, nom, true)
    fun signaler(compteId: String, nom: String, bloque: Boolean) = ouvrir(ActionModeration.SIGNALER, compteId, nom, bloque)

    private fun ouvrir(a: ActionModeration, id: String, n: String, bloque: Boolean) {
        compteId = id
        nom = n
        dejaBloque = bloque
        action = a
    }
}

@Composable
fun rememberModerationInternet(): ModerationInternet = remember { ModerationInternet() }

/**
 * Entrées du menu « ⋮ » : Bloquer ou Débloquer, puis Signaler. [complet]
 * nomme le compte Internet, pour les discussions qui mêlent SMS et Internet,
 * où « Bloquer » seul désigne déjà le blocage du numéro.
 */
@Composable
fun EntreesModeration(
    moderation: ModerationInternet,
    compteId: String,
    nom: String,
    bloque: Boolean,
    complet: Boolean,
    onFermerMenu: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Text(
                stringResource(
                    when {
                        bloque && complet -> R.string.blocage_debloquer_internet
                        bloque -> R.string.blocage_debloquer
                        complet -> R.string.blocage_bloquer_internet
                        else -> R.string.blocage_bloquer
                    },
                ),
            )
        },
        leadingIcon = { Icon(Icons.Outlined.Block, null) },
        onClick = {
            onFermerMenu()
            if (bloque) moderation.debloquer(compteId, nom) else moderation.bloquer(compteId, nom)
        },
    )
    DropdownMenuItem(
        text = { Text(stringResource(if (complet) R.string.blocage_signaler_internet else R.string.blocage_signaler)) },
        leadingIcon = { Icon(Icons.Outlined.Flag, null) },
        onClick = {
            onFermerMenu()
            moderation.signaler(compteId, nom, bloque)
        },
    )
}

/** Confirmations et feuille de signalement ; [onAvis] reçoit le texte à montrer (barre d'information). */
@Composable
fun DialoguesModeration(moderation: ModerationInternet, onAvis: (String) -> Unit) {
    val context = LocalContext.current
    val blocages = context.app.internet.blocages
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var enCours by remember { mutableStateOf(false) }

    fun executer(travail: suspend () -> Resultat, reussite: Int) {
        enCours = true
        scope.launch {
            val r = travail()
            enCours = false
            moderation.action = null
            when (r) {
                Resultat.Reussi -> onAvis(context.getString(reussite))
                is Resultat.Echec -> onAvis(r.message.ifBlank { context.getString(R.string.internet_erreur_generique) })
            }
        }
    }

    when (moderation.action) {
        ActionModeration.BLOQUER, ActionModeration.DEBLOQUER -> {
            val bloquer = moderation.action == ActionModeration.BLOQUER
            AlertDialog(
                onDismissRequest = { if (!enCours) moderation.action = null },
                title = {
                    Text(
                        stringResource(if (bloquer) R.string.blocage_confirmer_titre else R.string.blocage_debloquer_titre, moderation.nom),
                        modifier = Modifier.semantics { heading() },
                    )
                },
                text = { Text(stringResource(if (bloquer) R.string.blocage_confirmer_texte else R.string.blocage_debloquer_texte)) },
                confirmButton = {
                    TextButton(
                        enabled = !enCours,
                        onClick = {
                            if (bloquer) haptics.reject() else haptics.confirm()
                            val id = moderation.compteId
                            if (bloquer) executer({ blocages.bloquer(id) }, R.string.blocage_fait)
                            else executer({ blocages.debloquer(id) }, R.string.blocage_leve)
                        },
                    ) {
                        if (enCours) {
                            FindayLoader(size = 18.dp)
                        } else {
                            Text(
                                stringResource(if (bloquer) R.string.blocage_bloquer else R.string.blocage_debloquer),
                                color = if (bloquer) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                },
                dismissButton = {
                    TextButton(enabled = !enCours, onClick = { moderation.action = null }) { Text(stringResource(R.string.common_cancel)) }
                },
            )
        }
        ActionModeration.SIGNALER -> FeuilleSignalement(
            blocages = blocages,
            compteId = moderation.compteId,
            nom = moderation.nom,
            dejaBloque = moderation.dejaBloque,
            enCours = enCours,
            onFermer = { if (!enCours) moderation.action = null },
            onEnvoyer = { motif, details, joindre, bloquer ->
                haptics.confirm()
                val id = moderation.compteId
                executer(
                    { blocages.signaler(id, motif, details, joindre, bloquer) },
                    if (bloquer) R.string.signalement_envoye_bloque else R.string.signalement_envoye,
                )
            },
        )
        null -> Unit
    }
}

private val LIBELLES_MOTIF = mapOf(
    MotifSignalement.SPAM to R.string.signalement_motif_spam,
    MotifSignalement.HARCELEMENT to R.string.signalement_motif_harcelement,
    MotifSignalement.INAPPROPRIE to R.string.signalement_motif_inapproprie,
    MotifSignalement.USURPATION to R.string.signalement_motif_usurpation,
    MotifSignalement.AUTRE to R.string.signalement_motif_autre,
)

/**
 * Feuille de signalement : motif, détails, puis deux cases. Joindre les
 * messages est décoché par défaut : ils sont chiffrés de bout en bout, et
 * les envoyer en clair demande un accord explicite.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeuilleSignalement(
    blocages: BlocagesInternet,
    compteId: String,
    nom: String,
    dejaBloque: Boolean,
    enCours: Boolean,
    onFermer: () -> Unit,
    onEnvoyer: (MotifSignalement, String, Boolean, Boolean) -> Unit,
) {
    var motif by remember { mutableStateOf(MotifSignalement.SPAM) }
    var details by remember { mutableStateOf("") }
    var joindre by remember { mutableStateOf(false) }
    var bloquer by remember { mutableStateOf(!dejaBloque) }
    // Nombre de messages réellement joignables : la case dit exactement ce qui partira.
    var disponibles by remember { mutableIntStateOf(-1) }
    LaunchedEffect(compteId) { disponibles = runCatching { blocages.messagesAJoindre(compteId).size }.getOrDefault(0) }
    val valide = motif != MotifSignalement.AUTRE || details.isNotBlank()

    ModalBottomSheet(onDismissRequest = onFermer, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            Text(
                stringResource(R.string.signalement_titre, nom),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() },
            )
            SectionHeader(stringResource(R.string.signalement_motif))
            Column(Modifier.selectableGroup()) {
                MotifSignalement.entries.forEach { m ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = motif == m, role = Role.RadioButton, onClick = { motif = m })
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = motif == m, onClick = null)
                        Spacer(Modifier.width(16.dp))
                        Text(stringResource(LIBELLES_MOTIF.getValue(m)), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            OutlinedTextField(
                value = details,
                onValueChange = { details = it.take(BlocagesInternet.LIMITE_DETAILS) },
                label = {
                    Text(stringResource(if (motif == MotifSignalement.AUTRE) R.string.signalement_details_autre else R.string.signalement_details))
                },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            )
            if (disponibles > 0) {
                CaseACocher(
                    titre = pluralStringResource(R.plurals.signalement_joindre, disponibles, disponibles),
                    aide = stringResource(R.string.signalement_joindre_aide),
                    coche = joindre,
                    onChange = { joindre = it },
                )
            } else if (disponibles == 0) {
                Text(
                    stringResource(R.string.signalement_aucun_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
            if (!dejaBloque) {
                CaseACocher(titre = stringResource(R.string.signalement_bloquer_aussi), aide = null, coche = bloquer, onChange = { bloquer = it })
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.End) {
                TextButton(enabled = !enCours, onClick = onFermer) { Text(stringResource(R.string.common_cancel)) }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = valide && !enCours,
                    onClick = { onEnvoyer(motif, details, joindre && disponibles > 0, bloquer && !dejaBloque) },
                ) {
                    if (enCours) FindayLoader(size = 18.dp, color = MaterialTheme.colorScheme.onPrimary) else Text(stringResource(R.string.signalement_envoyer))
                }
            }
        }
    }
}

@Composable
private fun CaseACocher(titre: String, aide: String?, coche: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = coche, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(checked = coche, onCheckedChange = null)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(titre, style = MaterialTheme.typography.bodyLarge)
            if (aide != null) {
                Text(aide, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * À la place de la zone d'écriture (ou au-dessus, si les SMS restent
 * possibles) : le blocage se lève d'ici, sans passer par les réglages.
 */
@Composable
fun BandeauCompteBloque(texte: String, onDebloquer: () -> Unit, basEcran: Boolean = false) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            // Seul en bas d'écran : le fond passe sous la barre de navigation, le texte au-dessus.
            .then(if (basEcran) Modifier.navigationBarsPadding() else Modifier)
            .padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Block, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Text(
            texte,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onDebloquer) { Text(stringResource(R.string.blocage_debloquer)) }
    }
}
