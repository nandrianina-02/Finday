package com.finday.app.core.ui

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.system.Perms
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.sim.Sim
import kotlinx.coroutines.launch

/** Actions système partagées par tous les écrans. */
object Actions {

    /**
     * Passe un appel par Telecom (CDC 4). Sans l'autorisation d'appeler, on
     * ouvre le clavier du système avec le numéro prérempli : jamais d'appel
     * simulé (CDC 22). Les numéros d'urgence passent toujours par Telecom.
     */
    @SuppressLint("MissingPermission")
    fun placeCall(context: Context, number: String, account: PhoneAccountHandle? = null) {
        val uri = Uri.fromParts("tel", number, null)
        val telecom = context.getSystemService(TelecomManager::class.java)
        if (telecom != null && Perms.granted(context, android.Manifest.permission.CALL_PHONE)) {
            val extras = Bundle()
            if (account != null) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account)
            runCatching { telecom.placeCall(uri, extras) }.onSuccess { return }
        }
        runCatching {
            context.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun openUrl(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.common_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    fun email(context: Context, address: String) = openUrl(context, "mailto:$address")

    fun shareText(context: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * Copie dans le presse-papiers. Un code OTP est marqué sensible : Android
     * 13 et suivants ne l'affichent alors pas dans l'aperçu (CDC 17).
     */
    fun copy(context: Context, text: String, sensitive: Boolean = false) {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText("Finday", text)
        if (sensitive && Build.VERSION.SDK_INT >= 24) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
            }
        }
        cm.setPrimaryClip(clip)
        // Android 13+ affiche déjà sa propre confirmation de copie.
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.common_copied, Toast.LENGTH_SHORT).show()
    }

    /** Ouvre l'éditeur de contacts du système prérempli (repli si l'éditeur de Finday n'est pas accessible). */
    fun addToContactsIntent(number: String): Intent =
        Intent(Intent.ACTION_INSERT_OR_EDIT)
            .setType(android.provider.ContactsContract.Contacts.CONTENT_ITEM_TYPE)
            .putExtra(android.provider.ContactsContract.Intents.Insert.PHONE, number)
}

/**
 * Lance un appel en tenant compte de la double SIM (CDC 9) : SIM préférée
 * si elle est réglée, sinon demande à l'utilisateur, avec l'option de retenir
 * son choix.
 */
class CallLauncher internal constructor(private val start: (String) -> Unit) {
    operator fun invoke(number: String) = start(number)
}

@Composable
fun rememberCallLauncher(): CallLauncher {
    val context = LocalContext.current
    val container = context.app
    val scope = rememberCoroutineScope()
    var enAttente by remember { mutableStateOf<String?>(null) }

    enAttente?.let { numero ->
        SimPickerDialog(
            sims = container.sims.sims.value,
            onPick = { sim, retenir ->
                enAttente = null
                if (retenir) scope.launch { container.prefs.setCallAccountId(sim.accountId.orEmpty()) }
                Actions.placeCall(context, numero, sim.account)
            },
            onDismiss = { enAttente = null },
        )
    }

    return remember {
        CallLauncher { brut ->
            val numero = brut.trim()
            if (numero.isEmpty()) return@CallLauncher
            scope.launch {
                container.sims.refresh()
                val sims = container.sims.sims.value
                val pref = container.sims.byAccountId(container.prefs.current().callAccountId)
                when {
                    // Un code USSD ou un appel d'urgence ne doit jamais être retardé par un choix.
                    sims.size < 2 || PhoneNumbers.isUssd(numero) && pref != null -> Actions.placeCall(context, numero, pref?.account)
                    pref != null -> Actions.placeCall(context, numero, pref.account)
                    isEmergency(context, numero) -> Actions.placeCall(context, numero)
                    else -> enAttente = numero
                }
            }
        }
    }
}

private fun isEmergency(context: Context, number: String): Boolean =
    if (Build.VERSION.SDK_INT >= 29) {
        runCatching { context.getSystemService(android.telephony.TelephonyManager::class.java)?.isEmergencyNumber(number) == true }.getOrDefault(false)
    } else {
        @Suppress("DEPRECATION")
        android.telephony.PhoneNumberUtils.isEmergencyNumber(number)
    }

/** Choix de la SIM pour un appel ou un SMS (CDC 9). */
@Composable
fun SimPickerDialog(
    sims: List<Sim>,
    onPick: (Sim, Boolean) -> Unit,
    onDismiss: () -> Unit,
    showRemember: Boolean = true,
) {
    var retenir by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sim_choose)) },
        text = {
            Column {
                sims.forEach { sim ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(sim, retenir) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.SimCard, null,
                            tint = if (sim.color != 0) Color(sim.color) else MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(stringResource(R.string.sim_slot, sim.slotIndex + 1) + " · " + sim.label, style = MaterialTheme.typography.bodyLarge)
                            if (sim.carrier.isNotBlank() && sim.carrier != sim.label) {
                                Text(sim.carrier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (showRemember) {
                    Row(
                        Modifier.fillMaxWidth().toggleable(value = retenir, role = Role.Checkbox) { retenir = it }.padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = retenir, onCheckedChange = null, modifier = Modifier.size(40.dp))
                        Text(stringResource(R.string.sim_remember), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
