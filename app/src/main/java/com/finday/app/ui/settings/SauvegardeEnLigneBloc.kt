package com.finday.app.ui.settings

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.PersistableBundle
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.finday.app.R
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.util.Dates
import com.finday.app.data.backup.BackupException
import com.finday.app.data.restauration.AccesDrive
import com.finday.app.data.restauration.AutorisationDrive
import com.finday.app.data.restauration.CodeDansGestionnaire
import com.finday.app.data.restauration.CodeRestauration
import com.finday.app.data.restauration.CoffreCode
import com.finday.app.data.restauration.EchecSauvegarde
import com.finday.app.data.restauration.EtatSauvegardeEnLigne
import com.finday.app.data.restauration.IssueSauvegarde
import com.finday.app.data.restauration.SauvegardeDistante
import com.finday.app.data.restauration.SauvegardeEnLigne
import com.finday.app.data.restauration.ErreurDrive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException

/** Fenêtre ouverte par le bloc de sauvegarde en ligne. */
private sealed interface Fenetre {
    /** Un code vient d'être tiré ; [remplace] est la sauvegarde en ligne qu'il va remplacer, s'il y en a une. */
    data class NouveauCode(val code: String, val remplace: SauvegardeDistante?) : Fenetre

    data class VoirCode(val code: String) : Fenetre

    data class Restaurer(val distante: SauvegardeDistante) : Fenetre

    data class ConfirmerRemplacement(val distante: SauvegardeDistante) : Fenetre

    data object Desactiver : Fenetre
}

/**
 * Sauvegarde en ligne des discussions Internet, dans les réglages du compte :
 * activation avec un code de restauration, sauvegarde manuelle, état de la
 * dernière sauvegarde, et restauration sur un nouveau téléphone. Toute
 * demande d'autorisation Google part d'ici : l'arrière-plan ne fait que
 * constater qu'elle manque.
 */
@Composable
fun SauvegardeEnLigneBloc() {
    val context = LocalContext.current
    val activite = remember(context) { context.activiteHote() ?: context }
    val scope = rememberCoroutineScope()
    val flux = remember { SauvegardeEnLigne.etat(context) }
    val etat = flux.collectAsState().value ?: EtatSauvegardeEnLigne()

    var enCours by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var trouvee by remember { mutableStateOf<SauvegardeDistante?>(null) }
    var fenetre by remember { mutableStateOf<Fenetre?>(null) }
    var enAttente by remember { mutableStateOf<(suspend (String) -> Unit)?>(null) }

    fun texteErreur(e: Throwable): String {
        val texte = context.getString(
            when {
                e is ErreurDrive && e.apiDesactivee -> R.string.restau_erreur_api_desactivee
                e is ErreurDrive && e.autorisation -> R.string.restau_erreur_autorisation
                e is IOException -> R.string.restau_erreur_reseau
                else -> R.string.restau_erreur_drive
            },
        )
        // Le code et la raison de Google disent quoi corriger : affichés en petit, sans rien de personnel.
        return if (e is ErreurDrive) texte + " (" + e.code + (if (e.raison.isEmpty()) "" else " " + e.raison) + ")" else texte
    }

    suspend fun executer(jeton: String, action: suspend (String) -> Unit) {
        try {
            try {
                action(jeton)
            } catch (e: ErreurDrive) {
                if (e.code != 401) throw e
                // Jeton périmé gardé en cache par Google : on le jette et on réessaie une fois avec un neuf.
                AutorisationDrive.oublierJeton(context, jeton)
                val neuf = (AutorisationDrive.demander(activite) as? AccesDrive.Accorde)?.jeton ?: throw e
                action(neuf)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = texteErreur(e)
        } finally {
            enCours = false
        }
    }

    val consentement = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val suite = enAttente
        enAttente = null
        val jeton = if (r.resultCode == Activity.RESULT_OK) AutorisationDrive.lireRetour(activite, r.data) else null
        if (suite == null || jeton == null) {
            enCours = false
            if (suite != null) message = context.getString(R.string.restau_autorisation_refusee)
            return@rememberLauncherForActivityResult
        }
        scope.launch { executer(jeton, suite) }
    }

    /** Obtient un jeton Drive, en affichant le consentement de Google si nécessaire, puis lance [action]. */
    fun avecDrive(action: suspend (String) -> Unit) {
        if (enCours) return
        enCours = true
        message = null
        scope.launch {
            val acces = try {
                AutorisationDrive.demander(activite)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                enCours = false
                message = context.getString(R.string.restau_erreur_google)
                return@launch
            }
            when (acces) {
                is AccesDrive.Accorde -> executer(acces.jeton, action)
                is AccesDrive.AConfirmer -> {
                    enAttente = action
                    runCatching {
                        consentement.launch(IntentSenderRequest.Builder(acces.intention.intentSender).build())
                    }.onFailure {
                        enAttente = null
                        enCours = false
                        message = context.getString(R.string.restau_erreur_google)
                    }
                }
            }
        }
    }

    fun sauvegarderMaintenant(forcer: Boolean = false) = avecDrive { jeton ->
        message = when (val issue = SauvegardeEnLigne.sauvegarder(context, jeton, forcer)) {
            is IssueSauvegarde.Faite -> context.getString(R.string.restau_sauvegarde_faite)
            IssueSauvegarde.RienASauvegarder -> context.getString(R.string.restau_rien_a_sauvegarder)
            is IssueSauvegarde.Echec -> texteEchec(context, issue.raison)
        }
    }

    /** Cherche la sauvegarde en ligne ; sans sauvegarde, [sinon] décide de la suite. */
    fun chercherPuis(sinon: () -> Unit) = avecDrive { jeton ->
        val d = SauvegardeEnLigne.chercher(jeton)
        trouvee = d
        if (d != null) fenetre = Fenetre.Restaurer(d) else sinon()
    }

    // Sur un téléphone où Drive a déjà été autorisé pour ce compte Google (cas
    // d'un changement de téléphone), la sauvegarde se trouve sans rien afficher :
    // on la propose d'emblée. Sinon, rien ne s'ouvre tant que la personne n'a pas touché.
    LaunchedEffect(etat.active) {
        if (etat.active || trouvee != null) return@LaunchedEffect
        val acces = runCatching { AutorisationDrive.demander(activite) }.getOrNull()
        if (acces is AccesDrive.Accorde) {
            trouvee = runCatching { SauvegardeEnLigne.chercher(acces.jeton) }.getOrNull()
        }
    }

    Column(Modifier.fillMaxWidth().animateContentSize(tween(200))) {
        if (!etat.active) {
            val d = trouvee
            if (d != null) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(stringResource(R.string.restau_trouvee_titre), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        descriptionSauvegarde(context, d),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { fenetre = Fenetre.Restaurer(d) }, enabled = !enCours) {
                            Text(stringResource(R.string.restau_restaurer))
                        }
                        TextButton(onClick = { fenetre = Fenetre.ConfirmerRemplacement(d) }, enabled = !enCours) {
                            Text(stringResource(R.string.restau_nouveau_code_court))
                        }
                    }
                }
            } else {
                SettingRow(
                    title = stringResource(R.string.restau_activer),
                    subtitle = stringResource(R.string.restau_activer_texte),
                    icon = Icons.Outlined.Backup,
                    enabled = !enCours,
                    // S'il existe déjà une sauvegarde (autre téléphone), on propose de la restaurer avant d'en créer une autre.
                    onClick = { chercherPuis { fenetre = Fenetre.NouveauCode(CodeRestauration.generer(), null) } },
                    trailing = if (enCours) { { FindayLoader(size = 20.dp) } } else null,
                )
                SettingRow(
                    title = stringResource(R.string.restau_restaurer),
                    subtitle = stringResource(R.string.restau_restaurer_texte),
                    icon = Icons.Outlined.Restore,
                    enabled = !enCours,
                    onClick = { chercherPuis { message = context.getString(R.string.restau_aucune) } },
                )
            }
        } else {
            SettingRow(
                title = stringResource(R.string.restau_derniere),
                subtitle = if (etat.derniere > 0L) {
                    stringResource(
                        R.string.restau_derniere_detail,
                        Dates.full(etat.derniere),
                        Formatter.formatShortFileSize(context, etat.taille),
                        pluralStringResource(R.plurals.restau_messages, etat.messages, etat.messages),
                    )
                } else {
                    stringResource(R.string.restau_derniere_aucune)
                },
                icon = Icons.Outlined.CloudDone,
            )
            etat.echec?.let { echec ->
                Text(
                    texteEchec(context, echec),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                if (echec == EchecSauvegarde.AUTRE_TELEPHONE) {
                    SettingRow(
                        title = stringResource(R.string.restau_reprendre),
                        subtitle = stringResource(R.string.restau_reprendre_texte),
                        icon = Icons.Outlined.SwapHoriz,
                        enabled = !enCours,
                        onClick = { sauvegarderMaintenant(forcer = true) },
                    )
                }
            }
            SettingRow(
                title = stringResource(R.string.restau_sauvegarder_maintenant),
                subtitle = stringResource(R.string.restau_sauvegarder_texte),
                icon = Icons.Outlined.Backup,
                enabled = !enCours,
                onClick = { sauvegarderMaintenant() },
                trailing = if (enCours) { { FindayLoader(size = 20.dp) } } else null,
            )
            SettingRow(
                title = stringResource(R.string.restau_code),
                subtitle = stringResource(R.string.restau_code_texte),
                icon = Icons.Outlined.Password,
                onClick = {
                    val code = CoffreCode(context).lire()
                    if (code != null) fenetre = Fenetre.VoirCode(code) else message = texteEchec(context, EchecSauvegarde.CODE_ABSENT)
                },
            )
            SettingRow(
                title = stringResource(R.string.restau_desactiver),
                icon = Icons.Outlined.CloudOff,
                danger = true,
                enabled = !enCours,
                onClick = { fenetre = Fenetre.Desactiver },
            )
        }
        message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
    }

    when (val f = fenetre) {
        null -> Unit
        is Fenetre.NouveauCode -> FenetreCode(
            code = f.code,
            remplace = f.remplace,
            proposerEnregistrement = true,
            activite = activite,
            onFermer = { fenetre = null },
            onValider = {
                fenetre = null
                if (SauvegardeEnLigne.activer(context, f.code, adopter = f.remplace?.creeLe ?: 0L)) {
                    trouvee = null
                    sauvegarderMaintenant()
                } else {
                    message = context.getString(R.string.restau_erreur_coffre)
                }
            },
        )
        is Fenetre.VoirCode -> FenetreCode(
            code = f.code,
            remplace = null,
            proposerEnregistrement = false,
            activite = activite,
            onFermer = { fenetre = null },
            onValider = null,
        )
        is Fenetre.Restaurer -> FenetreRestauration(
            distante = f.distante,
            activite = activite,
            enCours = enCours,
            onFermer = { fenetre = null },
            onCodePerdu = { fenetre = Fenetre.ConfirmerRemplacement(f.distante) },
            onRestaurer = { code, onMauvaisCode ->
                avecDrive { jeton ->
                    try {
                        val (ajoutes, doublons) = SauvegardeEnLigne.restaurer(context, jeton, f.distante, code)
                        fenetre = null
                        trouvee = null
                        message = context.getString(
                            R.string.restau_restauree,
                            ajoutes,
                            doublons,
                        )
                    } catch (e: BackupException.WrongPassword) {
                        onMauvaisCode(context.getString(R.string.restau_code_incorrect))
                    } catch (e: BackupException) {
                        onMauvaisCode(context.getString(R.string.restau_illisible))
                    }
                }
            },
        )
        is Fenetre.ConfirmerRemplacement -> ConfirmDialog(
            title = stringResource(R.string.restau_remplacer_titre),
            text = stringResource(R.string.restau_remplacer_texte),
            confirmLabel = stringResource(R.string.restau_nouveau_code_court),
            onConfirm = { fenetre = Fenetre.NouveauCode(CodeRestauration.generer(), f.distante) },
            onDismiss = { if (fenetre is Fenetre.ConfirmerRemplacement) fenetre = null },
        )
        Fenetre.Desactiver -> AlertDialog(
            onDismissRequest = { fenetre = null },
            title = { Text(stringResource(R.string.restau_desactiver_titre), modifier = Modifier.semantics { heading() }) },
            text = { Text(stringResource(R.string.restau_desactiver_texte), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = {
                        fenetre = null
                        scope.launch { SauvegardeEnLigne.desactiver(context, null) }
                    }) { Text(stringResource(R.string.restau_desactiver_garder)) }
                    TextButton(onClick = {
                        fenetre = null
                        avecDrive { jeton -> SauvegardeEnLigne.desactiver(context, jeton) }
                    }) { Text(stringResource(R.string.restau_desactiver_supprimer), color = MaterialTheme.colorScheme.error) }
                }
            },
            dismissButton = { TextButton(onClick = { fenetre = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

/**
 * Le code affiché, à copier ou à ranger dans le gestionnaire de mots de
 * passe. Pour un nouveau code, l'enregistrement est proposé dès l'ouverture :
 * c'est le moyen le plus sûr de ne pas le perdre.
 */
@Composable
private fun FenetreCode(
    code: String,
    remplace: SauvegardeDistante?,
    proposerEnregistrement: Boolean,
    activite: Context,
    onFermer: () -> Unit,
    onValider: (() -> Unit)?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var retour by remember { mutableStateOf<String?>(null) }

    fun enregistrer() = scope.launch {
        retour = when (CodeDansGestionnaire.enregistrer(activite, code)) {
            CodeDansGestionnaire.Enregistrement.FAIT -> context.getString(R.string.restau_enregistre)
            CodeDansGestionnaire.Enregistrement.ANNULE -> null
            CodeDansGestionnaire.Enregistrement.INDISPONIBLE -> context.getString(R.string.restau_gestionnaire_indisponible)
        }
    }

    LaunchedEffect(code) { if (proposerEnregistrement) enregistrer() }

    AlertDialog(
        onDismissRequest = { if (onValider == null) onFermer() },
        title = { Text(stringResource(R.string.restau_code_titre), modifier = Modifier.semantics { heading() }) },
        text = {
            Column(Modifier.animateContentSize(tween(200))) {
                SelectionContainer {
                    Text(
                        CodeRestauration.afficher(code),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.sp,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        copierCode(context, code)
                        retour = context.getString(R.string.restau_copie)
                    }) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.restau_copier))
                    }
                    OutlinedButton(onClick = { enregistrer() }) {
                        Icon(Icons.Outlined.Password, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.restau_enregistrer))
                    }
                }
                retour?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.restau_code_avertissement), style = MaterialTheme.typography.bodyMedium)
                if (remplace != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.restau_code_remplace, dateSauvegarde(context, remplace.creeLe)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            if (onValider != null) {
                TextButton(onClick = onValider) { Text(stringResource(R.string.restau_code_garde)) }
            } else {
                TextButton(onClick = onFermer) { Text(stringResource(android.R.string.ok)) }
            }
        },
        dismissButton = if (onValider != null) {
            { TextButton(onClick = onFermer) { Text(stringResource(android.R.string.cancel)) } }
        } else {
            null
        },
    )
}

/**
 * Saisie du code pour restaurer. Le gestionnaire de mots de passe est
 * interrogé dès l'ouverture : si le code y est, le champ se remplit seul.
 * Sinon la saisie tolère minuscules, espaces et tirets.
 */
@Composable
private fun FenetreRestauration(
    distante: SauvegardeDistante,
    activite: Context,
    enCours: Boolean,
    onFermer: () -> Unit,
    onCodePerdu: () -> Unit,
    onRestaurer: (code: String, onMauvaisCode: (String) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saisie by remember { mutableStateOf("") }
    var erreur by remember { mutableStateOf<String?>(null) }

    fun retrouver() = scope.launch {
        CodeDansGestionnaire.retrouver(activite)?.let {
            saisie = CodeRestauration.afficher(it)
            erreur = null
        }
    }

    LaunchedEffect(distante.id) { retrouver() }

    val code = CodeRestauration.normaliser(saisie)
    AlertDialog(
        onDismissRequest = { if (!enCours) onFermer() },
        title = { Text(stringResource(R.string.restau_restaurer), modifier = Modifier.semantics { heading() }) },
        text = {
            Column(Modifier.animateContentSize(tween(200))) {
                Text(descriptionSauvegarde(context, distante), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = saisie,
                    onValueChange = { saisie = it.take(40); erreur = null },
                    label = { Text(stringResource(R.string.restau_code_saisie)) },
                    singleLine = true,
                    isError = erreur != null,
                    enabled = !enCours,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        keyboardType = KeyboardType.Password,
                    ),
                    supportingText = {
                        Text(
                            erreur ?: stringResource(
                                R.string.restau_code_compte,
                                CodeRestauration.caracteresUtiles(saisie).coerceAtMost(CodeRestauration.LONGUEUR),
                                CodeRestauration.LONGUEUR,
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { retrouver() }, enabled = !enCours) {
                    Text(stringResource(R.string.restau_chercher_gestionnaire))
                }
                TextButton(onClick = onCodePerdu, enabled = !enCours) {
                    Text(stringResource(R.string.restau_code_perdu))
                }
                if (enCours) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FindayLoader(size = 18.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.restau_restauration_en_cours), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (code != null) onRestaurer(code) { erreur = it } },
                enabled = code != null && !enCours,
            ) { Text(stringResource(R.string.restau_restaurer_court)) }
        },
        dismissButton = { TextButton(onClick = onFermer, enabled = !enCours) { Text(stringResource(R.string.restau_plus_tard)) } },
    )
}

private fun descriptionSauvegarde(context: Context, d: SauvegardeDistante): String {
    val messages = context.resources.getQuantityString(R.plurals.restau_messages, d.messages, d.messages)
    val date = dateSauvegarde(context, d.creeLe)
    return if (d.appareil.isNotBlank()) {
        context.getString(R.string.restau_description_appareil, date, d.appareil, messages)
    } else {
        context.getString(R.string.restau_description, date, messages)
    }
}

private fun texteEchec(context: Context, raison: EchecSauvegarde): String = context.getString(
    when (raison) {
        EchecSauvegarde.AUTORISATION -> R.string.restau_echec_autorisation
        EchecSauvegarde.API_DESACTIVEE -> R.string.restau_erreur_api_desactivee
        EchecSauvegarde.RESEAU -> R.string.restau_echec_reseau
        EchecSauvegarde.DRIVE -> R.string.restau_echec_drive
        EchecSauvegarde.CODE_ABSENT -> R.string.restau_echec_code
        EchecSauvegarde.AUTRE_TELEPHONE -> R.string.restau_echec_autre_telephone
    },
)

/**
 * Copie marquée sensible : Android 13 et suivants masquent alors le code dans
 * l'aperçu du presse-papiers. Sur les versions antérieures, l'extra est ignoré.
 */
private fun copierCode(context: Context, code: String) {
    val presse = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText(CodeDansGestionnaire.IDENTIFIANT, CodeRestauration.afficher(code))
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    presse.setPrimaryClip(clip)
}

private fun Context.activiteHote(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private fun dateSauvegarde(context: Context, ms: Long): String =
    if (ms > 0L) Dates.full(ms) else context.getString(R.string.restau_date_inconnue)
