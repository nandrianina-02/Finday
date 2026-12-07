package com.finday.app.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Telephony
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.system.Perms
import com.finday.app.core.ui.ConfirmDialog
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.SectionHeader
import com.finday.app.core.ui.SettingRow
import com.finday.app.core.ui.SwitchRow
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.util.Otp
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.changes
import com.finday.app.core.util.long
import com.finday.app.core.util.safeQuery
import com.finday.app.core.util.str
import com.finday.app.unichat.EtatCompte
import com.finday.app.unichat.Resultat
import com.finday.app.unichat.donnees.EtatChiffrement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Messagerie Internet, partagée avec UniChat. Désactivée par défaut : sans
 * elle, Finday reste entièrement locale (CDC 17). Une fois activée, on écrit
 * par Internet aux contacts qui utilisent Finday ou UniChat, et par SMS aux
 * autres, dans les mêmes conversations.
 */
@Composable
internal fun InternetSection() {
    val context = LocalContext.current
    val c = context.app
    val internet = c.internet
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val etat by internet.etat.collectAsStateWithLifecycle()
    val chiffrement by internet.chiffrement.collectAsStateWithLifecycle()
    val joignables by internet.contactsInternet.collectAsStateWithLifecycle()
    var enCours by remember { mutableStateOf(false) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var confirmeDeconnexion by remember { mutableStateOf(false) }
    var notifications by remember { mutableStateOf(internet.notificationsActivees()) }

    fun lancer(action: suspend () -> Resultat) {
        if (enCours) return
        enCours = true
        erreur = null
        scope.launch {
            when (val r = action()) {
                Resultat.Reussi -> haptics.confirm()
                is Resultat.Echec -> {
                    haptics.reject()
                    erreur = r.message
                }
            }
            enCours = false
        }
    }

    if (confirmeDeconnexion) {
        ConfirmDialog(
            title = stringResource(R.string.internet_logout_title),
            text = stringResource(R.string.internet_logout_text),
            confirmLabel = stringResource(R.string.internet_logout),
            onConfirm = { scope.launch { internet.deconnecter() } },
            onDismiss = { confirmeDeconnexion = false },
        )
    }

    SectionScaffold(stringResource(R.string.internet_title)) {
        item {
            Text(
                stringResource(R.string.internet_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        when (val e = etat) {
            EtatCompte.Deconnecte -> item {
                Connexion(enCours = enCours, erreur = erreur, onEnvoyer = { numero -> lancer { internet.demanderCode(numero) } })
            }
            is EtatCompte.CodeEnvoye -> item {
                SaisieCode(
                    numero = e.numero,
                    enCours = enCours,
                    erreur = erreur,
                    onValider = { code -> lancer { internet.verifierCode(code) } },
                    onAutreNumero = {
                        erreur = null
                        internet.annulerCode()
                    },
                )
            }
            is EtatCompte.NomRequis -> item {
                ChoixNom(enCours = enCours, erreur = erreur, onValider = { nom, pseudo -> lancer { internet.choisirNom(nom, pseudo) } })
            }
            is EtatCompte.Connecte -> {
                item { SectionHeader(stringResource(R.string.internet_account)) }
                item {
                    SettingRow(
                        title = e.nom.ifBlank { PhoneNumbers.pretty(e.numero) },
                        subtitle = stringResource(R.string.internet_connected_as, PhoneNumbers.pretty(e.numero)),
                        icon = Icons.Outlined.Cloud,
                    )
                }
                if (chiffrement == EtatChiffrement.A_RELIER) {
                    item {
                        SettingRow(
                            title = stringResource(R.string.internet_link_needed_title),
                            subtitle = stringResource(R.string.internet_link_needed_text),
                            icon = Icons.Outlined.WarningAmber,
                        )
                    }
                } else if (chiffrement == EtatChiffrement.PREPARATION) {
                    item {
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                            FindayLoader(size = 22.dp)
                            Spacer(Modifier.padding(start = 12.dp))
                            Text(stringResource(R.string.internet_preparing), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                item {
                    SettingRow(
                        title = stringResource(R.string.internet_reachable_title),
                        subtitle = pluralStringResource(R.plurals.internet_reachable_count, joignables.size, joignables.size),
                        icon = Icons.Outlined.Contacts,
                    )
                }
                item {
                    SwitchRow(
                        title = stringResource(R.string.internet_notifications),
                        subtitle = stringResource(R.string.internet_notifications_hint),
                        icon = Icons.Outlined.Notifications,
                        checked = notifications,
                        onChange = { v ->
                            notifications = v
                            scope.launch { if (v) internet.activerNotifications() else internet.desactiverNotifications() }
                        },
                    )
                }
                item {
                    SettingRow(
                        title = stringResource(R.string.internet_logout),
                        subtitle = stringResource(R.string.internet_logout_hint),
                        icon = Icons.Outlined.Logout,
                        onClick = { confirmeDeconnexion = true },
                    )
                }
            }
        }
    }
}

/** Numéro de cette carte SIM, si Android le connaît (souvent absent sur les SIM malgaches). */
@SuppressLint("MissingPermission", "HardwareIds")
private fun numeroDetecte(context: Context): String? {
    if (!Perms.granted(context, Perms.PHONE)) return null
    return runCatching {
        val sm = context.getSystemService(SubscriptionManager::class.java)
        val subs = sm?.activeSubscriptionInfoList.orEmpty()
        val numeros = if (Build.VERSION.SDK_INT >= 33) {
            subs.map { sm!!.getPhoneNumber(it.subscriptionId) }
        } else {
            @Suppress("DEPRECATION")
            subs.map { it.number }
        }
        @Suppress("DEPRECATION")
        val ligne = context.getSystemService(TelephonyManager::class.java)?.line1Number
        numeros.firstOrNull { !it.isNullOrBlank() } ?: ligne
    }.getOrNull()?.takeIf { it.isNotBlank() }
}

@Composable
private fun Connexion(enCours: Boolean, erreur: String?, onEnvoyer: (String) -> Unit) {
    val context = LocalContext.current
    var numero by remember { mutableStateOf(numeroDetecte(context)?.let { PhoneNumbers.pretty(it) }.orEmpty()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        OutlinedTextField(
            value = numero,
            onValueChange = { numero = it },
            label = { Text(stringResource(R.string.internet_phone)) },
            singleLine = true,
            leadingIcon = { androidx.compose.material3.Icon(Icons.Outlined.PhoneAndroid, null) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            isError = erreur != null,
            supportingText = { Text(erreur ?: stringResource(R.string.internet_phone_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = { onEnvoyer(numero) }, enabled = !enCours && numero.count(Char::isDigit) >= 9) {
            Text(stringResource(R.string.internet_send_code))
        }
    }
}

/**
 * Saisie du code reçu par SMS. Finday étant l'application SMS, elle le lit
 * elle-même dans le message qui arrive : l'utilisateur n'a rien à taper.
 */
@Composable
private fun SaisieCode(numero: String, enCours: Boolean, erreur: String?, onValider: (String) -> Unit, onAutreNumero: () -> Unit) {
    val context = LocalContext.current
    var code by remember { mutableStateOf("") }
    val depuis = remember { mutableLongStateOf(System.currentTimeMillis() - 60_000L) }
    LaunchedEffect(numero) {
        context.contentResolver.changes(Telephony.Sms.Inbox.CONTENT_URI).collectLatest {
            val lu = withContext(Dispatchers.IO) { codeRecu(context, depuis.longValue) }
            if (lu != null && code.isEmpty()) {
                code = lu
                onValider(lu)
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.internet_code_sent, PhoneNumbers.pretty(numero)), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.filter(Char::isDigit).take(8) },
            label = { Text(stringResource(R.string.internet_code)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            isError = erreur != null,
            supportingText = { Text(erreur ?: stringResource(R.string.internet_code_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onValider(code) }, enabled = !enCours && code.length >= 4) { Text(stringResource(R.string.internet_verify)) }
            TextButton(onClick = onAutreNumero, enabled = !enCours) { Text(stringResource(R.string.internet_other_number)) }
        }
    }
}

/** Code à usage unique du SMS le plus récent arrivé depuis [depuis] ; jamais journalisé (CDC 17). */
private fun codeRecu(context: Context, depuis: Long): String? =
    context.contentResolver.safeQuery(
        Telephony.Sms.Inbox.CONTENT_URI,
        arrayOf(Telephony.Sms.BODY, Telephony.Sms.DATE),
        "${Telephony.Sms.DATE} > ?",
        arrayOf(depuis.toString()),
        "${Telephony.Sms.DATE} DESC",
    )?.use { cur ->
        var trouve: String? = null
        while (trouve == null && cur.moveToNext()) {
            if (cur.long(Telephony.Sms.DATE) <= depuis) break
            trouve = Otp.extract(cur.str(Telephony.Sms.BODY))
        }
        trouve
    }

@Composable
private fun ChoixNom(enCours: Boolean, erreur: String?, onValider: (String, String) -> Unit) {
    var nom by remember { mutableStateOf("") }
    var pseudo by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.internet_name_intro), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = nom,
            onValueChange = { nom = it.take(60) },
            label = { Text(stringResource(R.string.internet_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = pseudo,
            onValueChange = { pseudo = it.lowercase().filter { ch -> ch.isLetterOrDigit() || ch == '.' || ch == '_' }.take(30) },
            label = { Text(stringResource(R.string.internet_username)) },
            singleLine = true,
            isError = erreur != null,
            supportingText = { Text(erreur ?: stringResource(R.string.internet_username_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = { onValider(nom.trim(), pseudo.trim()) }, enabled = !enCours && nom.isNotBlank() && pseudo.length >= 3) {
            Text(stringResource(R.string.internet_continue))
        }
    }
}
