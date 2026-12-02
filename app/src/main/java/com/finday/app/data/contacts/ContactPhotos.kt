package com.finday.app.data.contacts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Prépare une photo de contact (CDC 10) : orientation corrigée d'après les
 * données de l'appareil photo, recadrage carré centré, 720 px de côté au
 * plus, JPEG. Le répertoire d'Android attend une image carrée ; une photo
 * de 12 mégapixels serait de toute façon réduite par le système.
 */
object ContactPhotos {

    private const val COTE = 720

    suspend fun prepare(context: Context, uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bornes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bornes) }
            if (bornes.outWidth <= 0 || bornes.outHeight <= 0) return@runCatching null
            var echantillon = 1
            while (minOf(bornes.outWidth, bornes.outHeight) / (echantillon * 2) >= COTE) echantillon *= 2
            val brut = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = echantillon })
            } ?: return@runCatching null

            val rotation = resolver.openInputStream(uri)?.use { flux ->
                when (ExifInterface(flux).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f

            val cote = minOf(brut.width, brut.height)
            val x = (brut.width - cote) / 2
            val y = (brut.height - cote) / 2
            val echelle = if (cote > COTE) COTE.toFloat() / cote else 1f
            val m = Matrix().apply {
                postScale(echelle, echelle)
                if (rotation != 0f) postRotate(rotation)
            }
            val carre = Bitmap.createBitmap(brut, x, y, cote, cote, m, true)
            val out = ByteArrayOutputStream()
            carre.compress(Bitmap.CompressFormat.JPEG, 88, out)
            if (carre !== brut) carre.recycle()
            brut.recycle()
            out.toByteArray()
        }.getOrNull()
    }
}
