package com.finday.app.ui.qr

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.provider.ContactsContract.CommonDataKinds
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.finday.app.R
import com.finday.app.core.theme.FindayTheme
import com.finday.app.core.ui.FindayLoader
import com.finday.app.core.ui.rememberHaptics
import com.finday.app.core.util.VCard
import com.finday.app.data.contacts.ContactDetail
import com.finday.app.data.contacts.ContactDraft
import com.finday.app.data.contacts.ContactPhone
import com.finday.app.ui.contacts.toDraft
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Fiche vCard 3.0 minimale pour un QR code : nom, numéros, e-mails. Courte
 * exprès : moins il y a de données, plus le code est gros et facile à lire.
 */
internal fun vcardOf(d: ContactDetail): String {
    fun echap(v: String) = v.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\n", "\\n")
    return buildString {
        append("BEGIN:VCARD\nVERSION:3.0\n")
        append("N:").append(echap(d.familyName)).append(';').append(echap(d.givenName.ifBlank { if (d.familyName.isBlank()) d.name else "" })).append(";;;\n")
        append("FN:").append(echap(d.name)).append('\n')
        d.phones.forEach { p ->
            val type = when (p.type) {
                CommonDataKinds.Phone.TYPE_HOME -> "HOME"
                CommonDataKinds.Phone.TYPE_WORK -> "WORK"
                else -> "CELL"
            }
            append("TEL;TYPE=").append(type).append(':').append(p.number.filter { it.isDigit() || it == '+' }).append('\n')
        }
        d.emails.forEach { e -> append("EMAIL:").append(echap(e.value)).append('\n') }
        append("END:VCARD")
    }
}

/** QR code noir sur blanc : le contraste maximal se lit le mieux, quel que soit le thème. */
internal fun qrBitmap(text: String, size: Int): Bitmap? = runCatching {
    val hints = mapOf(
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.MARGIN to 1,
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
    )
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val w = m.width
    val h = m.height
    val pixels = IntArray(w * h)
    for (y in 0 until h) {
        val base = y * w
        for (x in 0 until w) pixels[base + x] = if (m.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }
    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(pixels, 0, w, 0, 0, w, h) }
}.getOrNull()

/** Partage de l'image du QR code par une copie servie par Finday. */
internal suspend fun shareQr(context: Context, bitmap: Bitmap, name: String) {
    val uri = withContext(Dispatchers.IO) {
        runCatching {
            val dossier = File(context.cacheDir, "partages").apply { mkdirs() }
            val f = File(dossier, "qr-contact.png")
            f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileProvider.getUriForFile(context, "${context.packageName}.fichiers", f)
        }.getOrNull()
    } ?: return
    val envoi = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_TEXT, name)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(envoi, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * Contact lu dans un QR code : vCard (le cas courant), MECARD (format des
 * anciens téléphones et de nombreux générateurs) ou simple numéro.
 * Null si le code ne contient pas de contact.
 */
internal fun draftFromQr(text: String): ContactDraft? {
    val t = text.trim()
    if (t.contains("BEGIN:VCARD", ignoreCase = true)) {
        return VCard.parse(t).firstOrNull()?.toDraft()
    }
    if (t.startsWith("MECARD:", ignoreCase = true)) {
        val champs = t.substring(7).split(Regex("""(?<!\\);""")).mapNotNull { f ->
            val i = f.indexOf(':')
            if (i <= 0) null else f.substring(0, i).uppercase() to f.substring(i + 1).replace("\\;", ";").replace("\\:", ":").replace("\\,", ",")
        }
        val nom = champs.firstOrNull { it.first == "N" }?.second.orEmpty()
        val (famille, prenom) = if (nom.contains(',')) nom.substringBefore(',').trim() to nom.substringAfter(',').trim() else "" to nom.trim()
        val tels = champs.filter { it.first == "TEL" }.map { ContactPhone(it.second.trim(), CommonDataKinds.Phone.TYPE_MOBILE, null) }
        val mails = champs.filter { it.first == "EMAIL" }.map { com.finday.app.data.contacts.Labeled(it.second.trim(), CommonDataKinds.Email.TYPE_OTHER, null) }
        if (nom.isBlank() && tels.isEmpty()) return null
        return ContactDraft(givenName = prenom, familyName = famille, phones = tels, emails = mails)
    }
    val numero = t.removePrefix("tel:").removePrefix("TEL:")
    if (numero.count { it.isDigit() } in 6..15 && numero.all { it.isDigit() || it in "+ -." }) {
        return ContactDraft(phones = listOf(ContactPhone(numero.trim(), CommonDataKinds.Phone.TYPE_MOBILE, null)))
    }
    return null
}

/** Fenêtre « QR code » d'un contact : le code sur une carte blanche, le nom, Partager. */
@Composable
internal fun QrDialog(detail: ContactDetail, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                QrCard(detail)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
            }
        }
    }
}

/** Carte du QR code avec le nom et le bouton Partager, commune à la fiche et à « Mon QR code ». */
@Composable
internal fun QrCard(detail: ContactDetail, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var image by remember(detail) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(detail) {
        image = withContext(Dispatchers.Default) { qrBitmap(vcardOf(detail), 720) }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            detail.name,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .widthIn(max = 300.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(FindayTheme.colors.qrBackground)
                .padding(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            val b = image
            if (b == null) {
                FindayLoader()
            } else {
                Image(
                    bitmap = b.asImageBitmap(),
                    contentDescription = stringResource(R.string.contact_qr_description, detail.name),
                    // Pas de lissage : les modules du code restent nets.
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.contact_qr_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                val b = image ?: return@Button
                haptics.tap()
                scope.launch { shareQr(context, b, detail.name) }
            },
            enabled = image != null,
        ) {
            Icon(Icons.Rounded.Share, null, Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.common_share))
        }
    }
}
