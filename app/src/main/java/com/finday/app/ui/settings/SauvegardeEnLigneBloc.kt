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
import androidx.compose.material.icons.outlined.Dialpad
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import com.finday.app.core.ui.ChampCode
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.util.Dates
import com.finday.app.data.backup.BackupException
import com.finday.app.data.restauration.AccesDrive
import com.finday.app.data.restauration.AutorisationDrive
import com.finday.app.data.restauration.CodeCoffre
import com.finday.app.data.restauration.CodeDansGestionnaire
import com.finday.app.data.restauration.CodeRestauration
import com.finday.app.data.restauration.CoffreCode
import com.finday.app.data.restauration.CoffreIndisponible
import com.finday.app.data.restauration.CoffreServeur
import com.finday.app.data.restauration.DriveAppData
import com.finday.app.data.restauration.EchecSauvegarde
import com.finday.app.data.restauration.EtatSauvegardeEnLigne
import com.finday.app.data.restauration.IssueOuverture
import com.finday.app.data.restauration.IssueSauvegarde
import com.finday.app.data.restauration.ModeProtection
import com.finday.app.data.restauration.SansCompteInternet
import com.finday.app.data.restauration.SauvegardeDistante
import com.finday.app.data.restauration.SauvegardeEnLigne
import com.finday.app.data.restauration.ErreurDrive
import com.finday.app.unichat.donnees.ErreurServeur
import com.finday.app.unichat.donnees.messageServeur
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException

/** Pourquoi la personne choisit un code à 6 chiffres. */
private enum class ObjetCode {
    /** Première activation, ou remplacement d'une sauvegarde dont le code est perdu. */
    ACTIVATION,

    /** Même clé, nouveau code : l'ancien n'est pas demandé, ce téléphone a la clé. */
    CHANGEMENT,

    /** Sauvegarde activée avec l'ancien code de 20 caractères, qui passe au code court. */
    PASSAGE,
}

/** Fenêtre ouverte par le bloc de sauvegarde en ligne. */
private sealed interface Fenetre {
    /** [remplace] : la sauvegarde en ligne que la nouvelle clé va remplacer, s'il y en a une. */
    data class ChoisirCode(val objet: ObjetCode, val remplace: SauvegardeDistante? = null) : Fenetre

    /** Ancien mode : le code de 20 caractères, à revoir, copier ou ranger. */
    data class VoirCode(val code: String) : Fenetre

    /** Ancien mode : saisie du code de 20 caractères. */
    data class Restaurer(val distante: SauvegardeDistante) : Fenetre

    /** Nouveau mode : saisie du code à 6 chiffres, quand Block Store n'a pas la clé. */
    data class SaisirCode(val distante: SauvegardeDistante) : Fenetre

    data class ConfirmerRemplacement(val distante: SauvegardeDistante) : Fenetre

    data object Desactiver : Fenetre
}

/**
 * Sauvegarde en ligne des discussions Internet, dans les réglages du compte
 * (affiché seulement avec un compte Internet connecté : le coffre du serveur
 * en dépend). Activation par le choix d'un code à 6 chiffres, sauvegarde
 * manuelle, changement de code, état de la dernière sauvegarde, et
 * restauration sur un nouveau téléphone : sans code si Block Store a la clé,
 * sinon avec le code. Les sauvegardes de l'ancien code de 20 caractères
 * restent restaurables. Toute demande d'autorisation Google part d'ici :
 * l'arrière-plan ne fait que constater qu'elle manque.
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
    /** Refus affiché dans la fenêtre du code (serveur injoignable, mauvais code, essais restants). */
    var erreurCode by remember { mutableStateOf<String?>(null) }
    var coffreDetruit by remember { mutableStateOf(false) }

    /** Message d'un échec du coffre : serveur, réseau, compte, Keystore. */
    fun texteCoffre(e: Throwable): String = when {
        e is SansCompteInternet -> context.getString(R.string.restau_sans_compte)
        e is CoffreIndisponible -> context.getString(R.string.restau_erreur_coffre)
        e is ErreurServeur && e.code == "coffre_indisponible" -> context.getString(R.string.restau_coffre_indisponible)
        // Les autres refus du serveur portent un message rédigé pour la personne (trop d'essais rapprochés...),
        // traduit par son code quand l'appli le connaît.
        e is ErreurServeur -> messageServeur(context, e)
        else -> context.getString(R.string.restau_serveur_injoignable)
    }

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

    fun restauree(resultat: Pair<Int, Int>) {
        fenetre = null
        trouvee = null
        message = context.getString(R.string.restau_restauree, resultat.first, resultat.second)
    }

    /**
     * Restaure [d] : avec l'ancien code, la saisie de ce code ; avec le
     * nouveau mode, d'abord la clé de Block Store, sans rien demander, puis le
     * code à 6 chiffres si elle n'y est pas ou n'ouvre pas cette sauvegarde.
     */
    suspend fun restaurerOuDemander(jeton: String, d: SauvegardeDistante) {
        if (SauvegardeEnLigne.modeRestauration(d) == ModeProtection.CODE) {
            fenetre = Fenetre.Restaurer(d)
            return
        }
        try {
            val r = SauvegardeEnLigne.restaurerSansCode(context, jeton, d)
            if (r != null) {
                restauree(r)
            } else {
                erreurCode = null
                coffreDetruit = false
                fenetre = Fenetre.SaisirCode(d)
            }
        } catch (e: BackupException.PasswordRequired) {
            // Indicateur de Drive démenti par l'en-tête : fichier réécrit par une version antérieure au coffre.
            fenetre = Fenetre.Restaurer(d)
        } catch (e: BackupException) {
            message = context.getString(R.string.restau_illisible)
        }
    }

    fun restaurer(d: SauvegardeDistante) = avecDrive { jeton -> restaurerOuDemander(jeton, d) }

    /** Code à 6 chiffres saisi : le serveur rend la clé (ou compte un essai), puis la sauvegarde est rangée. */
    fun restaurerAvecCode(d: SauvegardeDistante, code: String) {
        erreurCode = null
        avecDrive { jeton ->
            when (val issue = CoffreServeur.ouvrir(context, code)) {
                is IssueOuverture.Ouvert -> try {
                    restauree(SauvegardeEnLigne.restaurerAvecCle(context, jeton, d, issue.cle))
                } catch (e: BackupException.WrongPassword) {
                    // Le coffre a été remplacé depuis (nouvelle activation ailleurs) : sa clé n'ouvre plus ce fichier.
                    erreurCode = context.getString(R.string.restau_cle_differente)
                } catch (e: BackupException.PasswordRequired) {
                    fenetre = Fenetre.Restaurer(d)
                } catch (e: BackupException) {
                    erreurCode = context.getString(R.string.restau_illisible)
                }
                is IssueOuverture.MauvaisCode -> erreurCode = context.resources.getQuantityString(
                    R.plurals.restau_essais_restants,
                    issue.essaisRestants,
                    issue.essaisRestants,
                )
                IssueOuverture.Detruit -> {
                    coffreDetruit = true
                    erreurCode = context.getString(R.string.restau_coffre_detruit, CodeCoffre.ESSAIS)
                }
                IssueOuverture.Absent -> erreurCode = context.getString(R.string.restau_coffre_absent)
                is IssueOuverture.Echec -> erreurCode = texteCoffre(issue.erreur)
            }
        }
    }

    /** Code choisi et confirmé : activation, changement ou passage depuis l'ancien code. */
    fun enregistrerCode(f: Fenetre.ChoisirCode, code: String) {
        if (enCours) return
        enCours = true
        erreurCode = null
        message = null
        scope.launch {
            val r = try {
                when (f.objet) {
                    ObjetCode.ACTIVATION -> SauvegardeEnLigne.activerAvecCode(context, code, adopter = f.remplace?.creeLe ?: 0L)
                    ObjetCode.CHANGEMENT -> SauvegardeEnLigne.changerCode(context, code)
                    ObjetCode.PASSAGE -> SauvegardeEnLigne.passerAuCodeCourt(context, code)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                enCours = false
            }
            r.onSuccess {
                fenetre = null
                if (f.objet == ObjetCode.CHANGEMENT) {
                    message = context.getString(R.string.restau_code_change)
                } else {
                    trouvee = null
                    // La première sauvegarde (ou la première avec la clé) part tout de suite.
                    sauvegarderMaintenant()
                }
            }.onFailure { erreurCode = texteCoffre(it) }
        }
    }

    fun choisirCode(objet: ObjetCode, remplace: SauvegardeDistante? = null) {
        erreurCode = null
        fenetre = Fenetre.ChoisirCode(objet, remplace)
    }

    /** Cherche la sauvegarde en ligne ; sans sauvegarde, [sinon] décide de la suite. */
    fun chercherPuis(sinon: () -> Unit) = avecDrive { jeton ->
        val d = SauvegardeEnLigne.chercher(jeton)
        trouvee = d
        if (d == null) sinon()
    }

    /** Ligne « Restaurer » : cherche la sauvegarde puis l'ouvre aussitôt. */
    fun chercherEtRestaurer() = avecDrive { jeton ->
        val d = SauvegardeEnLigne.chercher(jeton)
        trouvee = d
        if (d != null) restaurerOuDemander(jeton, d) else message = context.getString(R.string.restau_aucune)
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
                        Button(onClick = { restaurer(d) }, enabled = !enCours) {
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
                    onClick = { chercherPuis { choisirCode(ObjetCode.ACTIVATION) } },
                    trailing = if (enCours) { { FindayLoader(size = 20.dp) } } else null,
                )
                SettingRow(
                    title = stringResource(R.string.restau_restaurer),
                    subtitle = stringResource(R.string.restau_restaurer_texte),
                    icon = Icons.Outlined.Restore,
                    enabled = !enCours,
                    onClick = { chercherEtRestaurer() },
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
            if (etat.mode == ModeProtection.CLE) {
                SettingRow(
                    title = stringResource(R.string.restau_changer_code),
                    subtitle = stringResource(R.string.restau_changer_code_texte),
                    icon = Icons.Outlined.Password,
                    enabled = !enCours,
                    onClick = { choisirCode(ObjetCode.CHANGEMENT) },
                )
            } else {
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
                    title = stringResource(R.string.restau_passer_code_court),
                    subtitle = stringResource(R.string.restau_passer_code_court_texte),
                    icon = Icons.Outlined.Dialpad,
                    enabled = !enCours,
                    onClick = { choisirCode(ObjetCode.PASSAGE) },
                )
            }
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
        is Fenetre.ChoisirCode -> FenetreChoixCode(
            objet = f.objet,
            remplace = f.remplace,
            enCours = enCours,
            erreurExterne = erreurCode,
            onSaisie = { erreurCode = null },
            onFermer = { fenetre = null },
            onValider = { code -> enregistrerCode(f, code) },
        )
        is Fenetre.VoirCode -> FenetreCode(
            code = f.code,
            activite = activite,
            onFermer = { fenetre = null },
        )
        is Fenetre.SaisirCode -> FenetreSaisieCode(
            distante = f.distante,
            enCours = enCours,
            erreur = erreurCode ?: message,
            detruit = coffreDetruit,
            onSaisie = { erreurCode = null },
            onFermer = { fenetre = null },
            onCodePerdu = { fenetre = Fenetre.ConfirmerRemplacement(f.distante) },
            onValider = { code -> restaurerAvecCode(f.distante, code) },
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
                    } catch (e: BackupException.CleRequise) {
                        // Fichier du nouveau mode malgré l'indicateur de Drive : il s'ouvre par Block Store ou le code court.
                        restaurerOuDemander(jeton, f.distante.copy(protection = DriveAppData.PROTECTION_CLE))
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
            onConfirm = { choisirCode(ObjetCode.ACTIVATION, f.distante) },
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
            dismissButton = { TextButton(onClick = { fenetre = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

/**
 * Ancien mode : le code de 20 caractères affiché, à copier ou à ranger dans
 * le gestionnaire de mots de passe. Plus aucun code de ce type n'est créé ;
 * ceux qui existent restent consultables tant que la personne n'est pas
 * passée au code à 6 chiffres.
 */
@Composable
private fun FenetreCode(
    code: String,
    activite: Context,
    onFermer: () -> Unit,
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

    AlertDialog(
        onDismissRequest = onFermer,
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
            }
        },
        confirmButton = { TextButton(onClick = onFermer) { Text(stringResource(R.string.common_ok)) } },
    )
}

/**
 * Choix du code à 6 chiffres, saisi deux fois. Les codes trop faciles
 * (répétitions, suites) sont refusés dès la première saisie : avec dix essais
 * seulement, ce sont eux qu'on essaierait d'abord. Les chiffres sont masqués :
 * c'est un secret que l'on choisit, pas un code reçu à recopier.
 */
@Composable
private fun FenetreChoixCode(
    objet: ObjetCode,
    remplace: SauvegardeDistante?,
    enCours: Boolean,
    erreurExterne: String?,
    onSaisie: () -> Unit,
    onFermer: () -> Unit,
    onValider: (String) -> Unit,
) {
    val context = LocalContext.current
    var premier by remember { mutableStateOf<String?>(null) }
    var saisie by remember { mutableStateOf("") }
    var erreur by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }

    fun suite(valeur: String) {
        val p = premier
        if (p == null) {
            if (CodeCoffre.faible(valeur)) {
                erreur = context.getString(R.string.restau_choisir_facile)
                saisie = ""
            } else {
                premier = valeur
                saisie = ""
                erreur = null
            }
            return
        }
        when (CodeCoffre.verifier(p, valeur)) {
            null -> onValider(p)
            CodeCoffre.Refus.DIFFERENTS -> {
                erreur = context.getString(R.string.restau_choisir_differents)
                premier = null
                saisie = ""
            }
            else -> {
                erreur = context.getString(R.string.restau_choisir_facile)
                premier = null
                saisie = ""
            }
        }
    }

    val refus = erreur ?: erreurExterne
    AlertDialog(
        onDismissRequest = { if (!enCours) onFermer() },
        title = {
            Text(
                stringResource(if (objet == ObjetCode.CHANGEMENT) R.string.restau_changer_code else R.string.restau_choisir_titre),
                modifier = Modifier.semantics { heading() },
            )
        },
        text = {
            // Dans la fenêtre elle-même : le champ doit être composé avant de recevoir le clavier.
            LaunchedEffect(premier) { runCatching { focus.requestFocus() } }
            Column(Modifier.animateContentSize(tween(200))) {
                Text(
                    stringResource(if (premier == null) R.string.restau_choisir_saisir else R.string.restau_choisir_confirmer),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                ChampCode(
                    valeur = saisie,
                    onValeur = {
                        saisie = it
                        erreur = null
                        onSaisie()
                    },
                    description = stringResource(R.string.restau_choisir_description),
                    enabled = !enCours,
                    erreur = refus != null,
                    masquer = true,
                    onComplet = { suite(it) },
                    modifier = Modifier.focusRequester(focus),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    refus ?: stringResource(R.string.restau_choisir_texte, CodeCoffre.ESSAIS),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (refus != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (remplace != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.restau_code_remplace, dateSauvegarde(context, remplace.creeLe)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (enCours) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FindayLoader(size = 18.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.restau_code_enregistrement), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { suite(saisie) }, enabled = saisie.length == CodeCoffre.LONGUEUR && !enCours) {
                Text(stringResource(if (premier == null) R.string.restau_suivant else R.string.restau_valider))
            }
        },
        dismissButton = { TextButton(onClick = onFermer, enabled = !enCours) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/**
 * Saisie du code à 6 chiffres pour restaurer, quand Block Store n'a pas la
 * clé. Après un mauvais code, le nombre d'essais restants s'affiche ; une fois
 * la clé détruite, seule reste la création d'un nouveau code.
 */
@Composable
private fun FenetreSaisieCode(
    distante: SauvegardeDistante,
    enCours: Boolean,
    erreur: String?,
    detruit: Boolean,
    onSaisie: () -> Unit,
    onFermer: () -> Unit,
    onCodePerdu: () -> Unit,
    onValider: (String) -> Unit,
) {
    val context = LocalContext.current
    var saisie by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    // Un refus vide le champ : le code suivant se tape sans effacer l'ancien.
    LaunchedEffect(erreur) { if (erreur != null) saisie = "" }

    AlertDialog(
        onDismissRequest = { if (!enCours) onFermer() },
        title = { Text(stringResource(R.string.restau_restaurer), modifier = Modifier.semantics { heading() }) },
        text = {
            Column(Modifier.animateContentSize(tween(200))) {
                Text(descriptionSauvegarde(context, distante), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.restau_saisir_texte),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!detruit) {
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                    Spacer(Modifier.height(12.dp))
                    ChampCode(
                        valeur = saisie,
                        onValeur = {
                            saisie = it
                            onSaisie()
                        },
                        description = stringResource(R.string.restau_choisir_description),
                        enabled = !enCours,
                        erreur = erreur != null,
                        masquer = true,
                        onComplet = { if (!enCours) onValider(it) },
                        modifier = Modifier.focusRequester(focus),
                    )
                }
                erreur?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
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
            if (!detruit) {
                TextButton(onClick = { onValider(saisie) }, enabled = saisie.length == CodeCoffre.LONGUEUR && !enCours) {
                    Text(stringResource(R.string.restau_restaurer_court))
                }
            }
        },
        dismissButton = { TextButton(onClick = onFermer, enabled = !enCours) { Text(stringResource(R.string.restau_plus_tard)) } },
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
