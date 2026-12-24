package com.finday.app.ui.contacts

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.finday.app.R
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.VCardEntry
import com.finday.app.data.contacts.Contact
import com.finday.app.data.contacts.ContactDraft
import com.finday.app.data.contacts.ContactPhone
import com.finday.app.data.contacts.Labeled
import java.text.Normalizer

/**
 * Initiale de rangement : « Élodie » se range sous E, un nom qui commence
 * par un chiffre ou un symbole sous « # » (CDC 10 : navigation par initiale).
 */
internal fun initialOf(name: String): Char {
    val c = name.trim().firstOrNull() ?: return '#'
    val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).firstOrNull() ?: c
    return if (base.isLetter()) base.uppercaseChar() else '#'
}

/**
 * Clé de teinte d'avatar : le numéro principal, comme dans les conversations
 * et le journal d'appels, pour qu'une personne garde la même couleur partout.
 */
internal fun Contact.avatarKey(): String = primaryNumber?.let { PhoneNumbers.key(it) }?.takeIf { it.isNotEmpty() } ?: name

/**
 * Partage de fiches au format vCard. Le fournisseur de contacts accorde
 * lui-même la lecture à l'application destinataire, comme l'application
 * Contacts du système (CDC 11 : partager).
 */
internal fun shareContacts(context: Context, lookupKeys: List<String>) {
    if (lookupKeys.isEmpty()) return
    val uri = if (lookupKeys.size == 1) {
        Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, lookupKeys.first())
    } else {
        Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_MULTI_VCARD_URI, Uri.encode(lookupKeys.joinToString(":")))
    }
    val send = Intent(Intent.ACTION_SEND)
        .setType(ContactsContract.Contacts.CONTENT_VCARD_TYPE)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching {
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Type de numéro déduit des paramètres TYPE d'un fichier VCF. */
private fun phoneTypeOf(t: String?): Int {
    val v = t.orEmpty().lowercase()
    return when {
        v.contains("home") -> CommonDataKinds.Phone.TYPE_HOME
        v.contains("work") -> CommonDataKinds.Phone.TYPE_WORK
        v.contains("fax") -> CommonDataKinds.Phone.TYPE_OTHER
        else -> CommonDataKinds.Phone.TYPE_MOBILE
    }
}

internal fun VCardEntry.toDraft(): ContactDraft = ContactDraft(
    givenName = givenName,
    familyName = familyName,
    organization = organization.orEmpty(),
    jobTitle = jobTitle.orEmpty(),
    phones = phones.map { (numero, type) -> ContactPhone(numero, phoneTypeOf(type), null) },
    emails = emails.map { Labeled(it, CommonDataKinds.Email.TYPE_OTHER, null) },
    addresses = listOfNotNull(address?.let { Labeled(it, CommonDataKinds.StructuredPostal.TYPE_HOME, null) }),
    note = note.orEmpty(),
    birthday = birthday.orEmpty(),
)

@Composable
internal fun BackIcon(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.common_back))
    }
}

/**
 * Vrai si l'un des numéros du contact est celui d'un compte Finday trouvé par la
 * découverte ([joignables] : numéro normalisé vers compte). Un contact sans numéro
 * normalisable (fixe, numéro étranger) n'est jamais joignable par Internet.
 */
internal fun Contact.estSurFinday(joignables: Map<String, com.finday.app.unichat.ContactInternet>): Boolean =
    joignables.isNotEmpty() && phones.any { p ->
        com.finday.app.unichat.donnees.normaliserTelephone(p.number)?.let { it in joignables } == true
    }
