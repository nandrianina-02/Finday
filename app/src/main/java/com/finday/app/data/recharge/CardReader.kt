package com.finday.app.data.recharge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.Closeable
import java.io.File

/**
 * Lecture de texte sur l'image d'une carte de recharge, entièrement sur le
 * téléphone (Tesseract) : aucune image ni aucun texte ne quitte l'appareil
 * (CDC 17). Un lecteur s'utilise depuis un seul fil d'exécution.
 */
class CardReader(private val context: Context) : Closeable {

    private val api = TessBaseAPI()
    private var pret = false

    /** Prépare le modèle (copié une fois depuis l'APK). Faux si la lecture est indisponible. */
    fun open(): Boolean {
        if (pret) return true
        pret = runCatching {
            val racine = File(context.filesDir, "tesseract")
            val dossier = File(racine, "tessdata").apply { mkdirs() }
            val modele = File(dossier, "eng.traineddata")
            if (!modele.exists() || modele.length() == 0L) {
                context.assets.open("tessdata/eng.traineddata").use { entree ->
                    modele.outputStream().use { entree.copyTo(it) }
                }
            }
            api.init(racine.absolutePath, "eng")
        }.getOrDefault(false)
        return pret
    }

    /** Chiffres lus dans la zone du cadre (bloc de texte, chiffres et séparateurs seulement). */
    fun readDigits(zone: Bitmap): String? {
        if (!pret) return null
        return runCatching {
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK)
            api.setVariable(TessBaseAPI.VAR_CHAR_WHITELIST, "0123456789 -")
            api.setImage(preparer(zone))
            api.getUTF8Text().also { api.clear() }
        }.getOrNull()
    }

    /** Texte libre de la carte entière, pour reconnaître l'opérateur imprimé. */
    fun readText(image: Bitmap): String? {
        if (!pret) return null
        return runCatching {
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            api.setVariable(TessBaseAPI.VAR_CHAR_WHITELIST, "")
            api.setImage(preparer(image))
            api.getUTF8Text().also { api.clear() }
        }.getOrNull()
    }

    override fun close() {
        runCatching { api.recycle() }
        pret = false
    }

    /**
     * Gris et contraste renforcé, taille ramenée vers 1 200 px de large :
     * Tesseract lit mieux un texte net de taille moyenne qu'une image brute.
     */
    private fun preparer(source: Bitmap): Bitmap {
        val largeur = source.width.coerceAtLeast(1)
        val echelle = (1200f / largeur).coerceIn(0.5f, 2.5f)
        val w = (source.width * echelle).toInt().coerceAtLeast(1)
        val h = (source.height * echelle).toInt().coerceAtLeast(1)
        val sortie = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val gris = ColorMatrix().apply { setSaturation(0f) }
        val contraste = 1.6f
        val decalage = -0.3f * 255f
        gris.postConcat(
            ColorMatrix(
                floatArrayOf(
                    contraste, 0f, 0f, 0f, decalage,
                    0f, contraste, 0f, 0f, decalage,
                    0f, 0f, contraste, 0f, decalage,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
        val pinceau = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(gris) }
        Canvas(sortie).apply {
            scale(echelle, echelle)
            drawBitmap(source, 0f, 0f, pinceau)
        }
        return sortie
    }
}
