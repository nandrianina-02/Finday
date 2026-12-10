package com.finday.app.data.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** Photo de fond proposée en ligne : identifiant chez Picsum et nom affiché. */
data class FondEnLigne(val id: Int, val nom: String)

/**
 * Fonds de discussion à télécharger. Les photos viennent de Picsum (photos
 * Unsplash, libres d'usage, sans clé ni compte) ; elles ont été choisies calmes
 * et peu détaillées, pour rester lisibles derrière les bulles.
 *
 * Rien n'est chargé sans geste de la personne : les vignettes (environ 7 Ko)
 * ne s'affichent qu'à la demande, et une photo (environ 140 Ko) ne se télécharge
 * qu'au toucher. Une photo téléchargée rejoint les photos de fond du dossier
 * privé et y reste : elle sert ensuite sans connexion.
 */
object FondsEnLigne {

    /** Préfixe des fichiers téléchargés : le nettoyage des photos de fond les épargne. */
    const val PREFIXE = "en-ligne-"

    val CATALOGUE = listOf(
        FondEnLigne(11, "Vallée"),
        FondEnLigne(13, "Rivage"),
        FondEnLigne(16, "Baie"),
        FondEnLigne(38, "Nuages"),
        FondEnLigne(53, "Ciel"),
        FondEnLigne(66, "Plaine"),
        FondEnLigne(74, "Large"),
        FondEnLigne(95, "Brume"),
        FondEnLigne(107, "Blé"),
        FondEnLigne(124, "Lagon"),
        FondEnLigne(131, "Halo"),
        FondEnLigne(135, "Crépuscule"),
        FondEnLigne(141, "Dune"),
        FondEnLigne(165, "Champ"),
    )

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    fun miniature(f: FondEnLigne): String = "https://picsum.photos/id/${f.id}/180/320"

    /** Format d'un écran de téléphone, assez grand pour rester net, assez petit pour un forfait mobile. */
    private fun image(f: FondEnLigne): String = "https://picsum.photos/id/${f.id}/900/1600"

    fun nomFichier(f: FondEnLigne): String = "$PREFIXE${f.id}.jpg"

    fun present(context: Context, f: FondEnLigne): Boolean =
        ChatPhotos.file(context, nomFichier(f)).let { it.exists() && it.length() > 0 }

    /** Retire la photo du téléphone ; elle reste proposée et se retélécharge au besoin. */
    suspend fun retirer(context: Context, f: FondEnLigne) = withContext(Dispatchers.IO) {
        ChatPhotos.file(context, nomFichier(f)).delete()
        Unit
    }

    /**
     * Télécharge la photo et la range parmi les photos de fond. Nom du fichier, ou
     * null en cas d'échec (hors connexion, réponse illisible). L'image est décodée
     * puis réécrite : un fichier corrompu ou qui ne serait pas une image n'est
     * jamais gardé.
     */
    suspend fun telecharger(context: Context, f: FondEnLigne): String? = withContext(Dispatchers.IO) {
        runCatching {
            val octets = client.newCall(Request.Builder().url(image(f)).build()).execute().use { r ->
                if (!r.isSuccessful) return@runCatching null
                r.body?.bytes()
            } ?: return@runCatching null
            val photo = BitmapFactory.decodeByteArray(octets, 0, octets.size) ?: return@runCatching null
            val final = ChatPhotos.file(context, nomFichier(f))
            final.parentFile?.mkdirs()
            // Écrit à côté puis renommé : une coupure en plein écriture ne laisse pas d'image à moitié.
            val temporaire = File(final.parentFile, "${final.name}.part")
            temporaire.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            if (!temporaire.renameTo(final)) {
                temporaire.delete()
                return@runCatching null
            }
            final.name
        }.getOrNull()
    }
}
