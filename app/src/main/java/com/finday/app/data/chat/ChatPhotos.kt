package com.finday.app.data.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Photos de fond des discussions : une copie réduite est gardée dans le
 * dossier privé, pour survivre à la suppression de l'original et ne pas
 * dépendre d'une autorisation temporaire.
 */
object ChatPhotos {
    private const val COTE_MAX = 1600

    private fun dossier(context: Context) = File(context.filesDir, "chat_photos")

    fun file(context: Context, name: String): File = File(dossier(context), File(name).name)

    /** Nom du fichier créé, ou null si l'image est illisible. */
    suspend fun import(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val image = decoder(context, uri) ?: return@runCatching null
            val nom = "${UUID.randomUUID()}.jpg"
            dossier(context).mkdirs()
            file(context, nom).outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            nom
        }.getOrNull()
    }

    private fun decoder(context: Context, uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= 28) {
            // ImageDecoder applique l'orientation enregistrée par l'appareil photo.
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                val plus = maxOf(info.size.width, info.size.height)
                if (plus > COTE_MAX) {
                    d.setTargetSize(info.size.width * COTE_MAX / plus, info.size.height * COTE_MAX / plus)
                }
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val mesures = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, mesures) }
        var reduction = 1
        while (maxOf(mesures.outWidth, mesures.outHeight) / reduction > COTE_MAX) reduction *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = reduction }
        val image = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: return null
        // Avant Android 9, l'orientation de l'appareil photo est à appliquer soi-même.
        val orientation = context.contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
        val angle = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return image
        }
        return Bitmap.createBitmap(image, 0, 0, image.width, image.height, Matrix().apply { postRotate(angle) }, true)
    }

    /**
     * Efface les copies qu'aucun style n'utilise plus ; les toutes récentes sont épargnées,
     * ainsi que les fonds téléchargés ([FondsEnLigne]) : ils resservent sans connexion.
     */
    suspend fun prune(context: Context, used: Set<String>) = withContext(Dispatchers.IO) {
        val limite = System.currentTimeMillis() - 60_000
        dossier(context).listFiles()
            ?.filter { it.name !in used && it.lastModified() < limite && !it.name.startsWith(FondsEnLigne.PREFIXE) }
            ?.forEach { it.delete() }
        Unit
    }
}
