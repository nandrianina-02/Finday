package com.finday.app.data.recharge

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.Closeable
import java.util.concurrent.TimeUnit

/**
 * Lecture de texte sur l'image d'une carte de recharge, entièrement sur le
 * téléphone : le modèle de ML Kit est livré dans l'application, aucune image
 * ni aucun texte ne quitte l'appareil (CDC 17).
 *
 * ML Kit a remplacé Tesseract : Tesseract demandait une bande de chiffres
 * découpée et prétraitée, puis une seconde lecture de la carte entière pour
 * l'opérateur, plusieurs secondes sur un téléphone d'entrée de gamme. ML Kit
 * lit l'image entière en une passe, plus juste sur une photo de caméra, et
 * donne la position de chaque ligne : le code se choisit d'après le cadre,
 * l'opérateur d'après le reste de la carte, sur la même lecture.
 *
 * Les appels sont bloquants : à faire depuis un fil d'exécution de travail.
 */
class CardReader : Closeable {

    private val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /**
     * Charge le modèle sur une image vide, pendant que la carte est placée :
     * sinon la première vraie lecture paie ce chargement.
     */
    fun prechauffer() {
        runCatching {
            val vide = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            Tasks.await(client.process(InputImage.fromBitmap(vide, 0)), DELAI_S, TimeUnit.SECONDS)
        }
    }

    /** Lignes lues sur une image droite, avec leur position en pixels de cette image. Null si la lecture échoue. */
    fun lire(image: Bitmap): LectureCarte? = runCatching {
        val resultat = Tasks.await(client.process(InputImage.fromBitmap(image, 0)), DELAI_S, TimeUnit.SECONDS)
        val lignes = resultat.textBlocks.flatMap { bloc ->
            bloc.lines.mapNotNull { ligne ->
                val b = ligne.boundingBox ?: return@mapNotNull null
                LigneLue(ligne.text, b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), ligne.confidence)
            }
        }
        LectureCarte(resultat.text, lignes)
    }.getOrNull()

    override fun close() {
        runCatching { client.close() }
    }

    private companion object {
        /** Au-delà, l'image est abandonnée : la suivante sera plus récente. */
        const val DELAI_S = 3L
    }
}
