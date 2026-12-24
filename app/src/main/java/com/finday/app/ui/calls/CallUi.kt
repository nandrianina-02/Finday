package com.finday.app.ui.calls

import com.finday.app.core.util.Operators
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallMade
import androidx.compose.material.icons.rounded.CallMissed
import androidx.compose.material.icons.rounded.CallReceived
import androidx.compose.material.icons.rounded.PhoneDisabled
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.calls.CallType
import com.finday.app.data.contacts.Contact

/**
 * Clé de teinte d'avatar d'un numéro, calculée comme dans Contacts (`avatarKey`) :
 * une même personne garde la même couleur dans le journal, sa fiche et ses
 * conversations, quel que soit le format du numéro (« +261 34… » ou « 034… »).
 */
fun cleAvatar(numero: String?, repli: String? = null): String? =
    PhoneNumbers.key(numero).takeIf { it.isNotEmpty() } ?: repli ?: numero

/** Pictogramme et libellé d'un type d'appel (CDC 5). */
data class CallTypeVisual(val icon: ImageVector, val label: Int, val alert: Boolean)

@Suppress("DEPRECATION")
fun visualOf(type: CallType): CallTypeVisual = when (type) {
    CallType.INCOMING -> CallTypeVisual(Icons.Rounded.CallReceived, R.string.call_type_incoming, false)
    CallType.OUTGOING -> CallTypeVisual(Icons.Rounded.CallMade, R.string.call_type_outgoing, false)
    CallType.MISSED -> CallTypeVisual(Icons.Rounded.CallMissed, R.string.call_type_missed, true)
    CallType.REJECTED -> CallTypeVisual(Icons.Rounded.PhoneDisabled, R.string.call_type_rejected, true)
    CallType.BLOCKED -> CallTypeVisual(Icons.Rounded.Block, R.string.call_type_blocked, false)
    CallType.VOICEMAIL -> CallTypeVisual(Icons.Rounded.Voicemail, R.string.call_type_voicemail, false)
    CallType.OTHER -> CallTypeVisual(Icons.Rounded.Call, R.string.call_type_other, false)
}

@Composable
fun CallTypeIcon(type: CallType, modifier: Modifier = Modifier) {
    val v = visualOf(type)
    Icon(
        v.icon,
        contentDescription = null,
        tint = if (v.alert) FindayTheme.colors.missed else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.size(16.dp),
    )
}

/**
 * Contact correspondant à un numéro : l'index du répertoire d'abord (immédiat),
 * puis une recherche système pour les numéros que l'index ne rapproche pas.
 */
@Composable
fun rememberContactFor(number: String?): Contact? {
    val container = LocalContext.current.app
    val index by container.contacts.index.collectAsStateWithLifecycle()
    val direct = remember(index, number) { index.find(number) }
    val recherche by produceState<Contact?>(null, number, direct) {
        value = if (direct == null && !number.isNullOrBlank()) container.contacts.lookup(number) else null
    }
    return direct ?: recherche
}

/**
 * Libellé discret de l'opérateur d'un numéro malgache (« Yas », « Orange »,
 * « Airtel »). Quand la SIM utilisée est d'un autre opérateur, il passe en
 * couleur neutre et le lecteur d'écran l'annonce : un appel ou un SMS entre
 * opérateurs est souvent plus cher.
 */
@Composable
fun OperatorTag(number: String?, simCarrier: String?, modifier: Modifier = Modifier) {
    val op = Operators.of(number) ?: return
    val sim = Operators.ofCarrierName(simCarrier)
    val autre = sim != null && sim != op
    val description = if (autre) stringResource(R.string.call_operator_other, op.label) else op.label
    Text(
        op.label,
        style = MaterialTheme.typography.labelSmall,
        color = if (autre) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        maxLines = 1,
        modifier = modifier.semantics { contentDescription = description },
    )
}

/**
 * Nom de l'opérateur de la SIM d'un appel du journal ; en simple SIM, celui
 * de l'unique carte. Null si inconnu.
 */
@Composable
fun rememberSimCarrier(accountId: String?): String? {
    val container = LocalContext.current.app
    val sims by container.sims.sims.collectAsStateWithLifecycle()
    return remember(sims, accountId) {
        val sim = container.sims.byAccountId(accountId) ?: sims.singleOrNull()
        sim?.let { it.carrier + " " + it.label }
    }
}
