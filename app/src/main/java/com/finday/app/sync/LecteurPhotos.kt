package com.finday.app.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract
import com.finday.app.data.contacts.Contact
import java.io.ByteArrayOutputStream

/**
 * Vignettes des contacts pour Finday sur le web (FINDAY.md section 3, type
 * `photos`). Chaque photo est réduite à 96 px et recompressée en JPEG : le web
 * n'affiche que de petits avatars, et le quota du compte est de 20 Mio.
 *
 * Décoder trois cents images à chaque passe serait gaspillé : le résultat est
 * gardé en mémoire sous « contact:photo », où l'identifiant de photo change
 * dès que le contact en reçoit une autre. Seule une photo modifiée est donc
 * relue ; les autres reviennent du cache, et leur bloc garde la même empreinte.
 */
class LecteurPhotos(private val context: Context) {

    /** Clé « contact:photo » vers la vignette ; [VIDE] pour une photo illisible, afin de ne pas la redécoder. */
    private val cache = HashMap<String, ByteArray>()

    /** Contacts qui ont une photo, dans l'ordre reçu, au plus [FormatBlocs.PHOTOS_MAX]. */
    fun lire(contacts: List<Contact>): List<PhotoSource> {
        val avecPhoto = contacts.filter { it.photoUri != null && it.phones.isNotEmpty() }.take(FormatBlocs.PHOTOS_MAX)
        if (avecPhoto.isEmpty()) {
            cache.clear()
            return emptyList()
        }
        val identifiants = identifiantsDePhoto()
        val vivantes = HashSet<String>()
        val sortie = ArrayList<PhotoSource>()
        for (c in avecPhoto) {
            val cle = "${c.id}:${identifiants[c.id] ?: c.photoUri}"
            vivantes += cle
            val jpeg = cache.getOrPut(cle) { vignette(c.photoUri!!) ?: VIDE }
            if (jpeg.isNotEmpty()) sortie += PhotoSource(c.phones.map { it.number }, jpeg)
        }
        // Une photo retirée ou remplacée ne doit pas rester en mémoire.
        cache.keys.retainAll(vivantes)
        return sortie
    }

    /** Identifiant de photo de chaque contact : il change quand la photo change, contrairement à l'adresse de la vignette. */
    private fun identifiantsDePhoto(): Map<Long, Long> {
        val out = HashMap<Long, Long>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.PHOTO_FILE_ID),
                "${ContactsContract.Contacts.PHOTO_FILE_ID} IS NOT NULL",
                null,
                null,
            )?.use { c ->
                while (c.moveToNext()) out[c.getLong(0)] = c.getLong(1)
            }
        }
        return out
    }

    private fun vignette(uri: String): ByteArray? = runCatching {
        val u = Uri.parse(uri)
        val bornes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bornes) }
        if (bornes.outWidth <= 0 || bornes.outHeight <= 0) return@runCatching null
        // Sous-échantillonnage par puissance de deux, puis réduction exacte : évite de charger une grande image entière.
        var pas = 1
        while (minOf(bornes.outWidth, bornes.outHeight) / (pas * 2) >= COTE) pas *= 2
        val brut = context.contentResolver.openInputStream(u)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = pas })
        } ?: return@runCatching null
        val carre = recadrer(brut)
        if (carre !== brut) brut.recycle()
        val reduit = Bitmap.createScaledBitmap(carre, COTE, COTE, true)
        if (reduit !== carre) carre.recycle()
        try {
            // La qualité baisse jusqu'à tenir sous la borne ; une photo qui n'y parvient pas est laissée de côté.
            QUALITES.firstNotNullOfOrNull { q ->
                val flux = ByteArrayOutputStream()
                reduit.compress(Bitmap.CompressFormat.JPEG, q, flux)
                flux.toByteArray().takeIf { it.size <= FormatBlocs.PHOTO_OCTETS_MAX }
            }
        } finally {
            reduit.recycle()
        }
    }.getOrNull()

    /** Carré centré : l'avatar est rond, une photo en hauteur ne doit pas être écrasée. */
    private fun recadrer(b: Bitmap): Bitmap {
        val cote = minOf(b.width, b.height)
        if (b.width == b.height) return b
        return Bitmap.createBitmap(b, (b.width - cote) / 2, (b.height - cote) / 2, cote, cote)
    }

    private companion object {
        const val COTE = 96
        val QUALITES = listOf(70, 55, 40)
        val VIDE = ByteArray(0)
    }
}
