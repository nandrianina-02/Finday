package com.finday.app.core.appel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat

/**
 * Photo de la personne dans la notification d'appel entrant. Quand le téléphone
 * est déverrouillé et utilisé, Android n'ouvre pas l'écran d'appel : il montre
 * un bandeau. La photo y figure donc aussi, pour les appels téléphoniques
 * comme pour les appels Internet : la photo choisie pour ce correspondant
 * (PhotosAppel), sinon celle du contact. Tout reste sur le téléphone.
 */
object IconeAppel {
    private const val COTE = 256

    /** [cles] : clés de [PhotosAppel] essayées dans l'ordre ; [numero] sert à trouver la photo du contact. */
    fun pour(context: Context, cles: List<String?>, numero: String?): Bitmap? = runCatching {
        val photoContact = numero?.takeIf { it.isNotBlank() }?.let { photoContact(context, it) }
        val reglage = PhotosAppel.resoudre(PhotosAppel.reglages(context).value, cles, photoContact)
        val uri = reglage?.fichier?.let { Uri.fromFile(PhotosAppel.fichier(context, it)) }
            ?: (reglage?.uriContact ?: photoContact)?.let(Uri::parse)
        uri?.let { decoder(context, it) }
    }.getOrNull()

    /** Personne de la notification CallStyle, avec sa photo quand on en a une. */
    fun personne(nom: String, photo: Bitmap?): Person =
        Person.Builder().setName(nom).setImportant(true)
            .apply { if (photo != null) setIcon(IconCompat.createWithBitmap(photo)) }
            .build()

    private fun photoContact(context: Context, numero: String): String? {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(numero))
        return context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.PHOTO_URI), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }

    /** Lecture réduite : une photo de plusieurs mégapixels n'a rien à faire dans une notification. */
    private fun decoder(context: Context, uri: Uri): Bitmap? {
        val bornes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bornes) }
        if (bornes.outWidth <= 0 || bornes.outHeight <= 0) return null
        var echelle = 1
        while (bornes.outWidth / (echelle * 2) >= COTE && bornes.outHeight / (echelle * 2) >= COTE) echelle *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = echelle }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }
}
