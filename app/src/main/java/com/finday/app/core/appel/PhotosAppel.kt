package com.finday.app.core.appel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import com.finday.app.core.util.PhoneNumbers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Filtre de couleur appliqué à la photo d'appel. */
@Serializable
enum class FiltrePhoto { AUCUN, NOIR_BLANC, SEPIA, CHAUD, FROID, VIF, CONTRASTE }

/** Façon d'afficher la photo : filtre, flou (dp) et voile sombre qui garde le texte lisible. */
@Serializable
data class RenduPhoto(
    val filtre: FiltrePhoto = FiltrePhoto.AUCUN,
    val flou: Float = 0f,
    val assombrir: Float = PhotosAppel.ASSOMBRIR_DEFAUT,
) {
    /** Valeurs ramenées dans leurs bornes : un fichier modifié à la main ne casse pas l'écran d'appel. */
    fun borne(): RenduPhoto = copy(
        flou = flou.takeIf { it.isFinite() }?.coerceIn(PhotosAppel.FLOU) ?: 0f,
        assombrir = assombrir.takeIf { it.isFinite() }?.coerceIn(PhotosAppel.ASSOMBRIR) ?: PhotosAppel.ASSOMBRIR_DEFAUT,
    )
}

/** Réglage propre à un correspondant. */
@Serializable
data class ReglagePhotoAppel(
    /** Photo choisie (nom de fichier dans le dossier privé) ; null : la photo du contact. */
    val fichier: String? = null,
    val rendu: RenduPhoto = RenduPhoto(),
    /** Nom affiché dans la liste des réglages, retenu au moment du choix. */
    val nom: String = "",
)

@Serializable
data class ReglagesPhotosAppel(
    /** Photo du contact en plein écran pour tous les appels entrants (désactivé par défaut). */
    val pleinEcran: Boolean = false,
    /** Rendu appliqué à la photo du contact quand aucun réglage propre n'existe. */
    val defaut: RenduPhoto = RenduPhoto(),
    /** Clé « tel:<clé du numéro> » ou « net:<compte Internet> ». */
    val parCorrespondant: Map<String, ReglagePhotoAppel> = emptyMap(),
)

/** Ce que l'écran d'appel affiche : une photo copiée par Finday, ou la photo du contact. */
data class PhotoResolue(
    val fichier: String?,
    val uriContact: String?,
    val rendu: RenduPhoto,
)

/**
 * Photo en plein écran à l'appel entrant. Les réglages et les photos choisies
 * restent dans le dossier privé de Finday ; rien ne quitte le téléphone. Le
 * dossier privé n'est lisible qu'après le premier déverrouillage : avant, la
 * lecture échoue et l'écran d'appel garde son avatar rond.
 */
object PhotosAppel {
    const val ASSOMBRIR_DEFAUT = 0.35f
    val FLOU = 0f..24f
    val ASSOMBRIR = 0f..0.8f
    private const val COTE_MAX = 1600
    private const val DOSSIER = "photos_appel"
    private const val FICHIER_REGLAGES = "reglages.json"

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    fun cleTelephone(numero: String?): String? = PhoneNumbers.key(numero).takeIf { it.isNotEmpty() }?.let { "tel:$it" }

    fun cleInternet(utilisateurId: String?): String? = utilisateurId?.takeIf { it.isNotBlank() }?.let { "net:$it" }

    // --- Pur, testable -------------------------------------------------------------------

    fun encoder(r: ReglagesPhotosAppel): String = json.encodeToString(ReglagesPhotosAppel.serializer(), r)

    fun decoder(texte: String?): ReglagesPhotosAppel {
        if (texte.isNullOrBlank()) return ReglagesPhotosAppel()
        val r = runCatching { json.decodeFromString(ReglagesPhotosAppel.serializer(), texte) }.getOrNull() ?: return ReglagesPhotosAppel()
        return r.copy(
            defaut = r.defaut.borne(),
            parCorrespondant = r.parCorrespondant.mapValues { (_, v) ->
                // Un nom de fichier ne désigne jamais un autre dossier.
                v.copy(rendu = v.rendu.borne(), fichier = v.fichier?.let { File(it).name }?.takeIf { it.isNotBlank() })
            },
        )
    }

    /**
     * Photo à afficher pour un appel. [cles] sont essayées dans l'ordre (compte
     * Internet puis numéro, par exemple) ; un réglage propre l'emporte sur le
     * réglage général. Null : écran d'appel ordinaire, avec l'avatar rond.
     */
    fun resoudre(reglages: ReglagesPhotosAppel, cles: List<String?>, photoContact: String?): PhotoResolue? {
        val propre = cles.firstNotNullOfOrNull { c -> c?.let { reglages.parCorrespondant[it] } }
        if (propre != null) {
            if (propre.fichier != null) return PhotoResolue(propre.fichier, null, propre.rendu)
            return photoContact?.let { PhotoResolue(null, it, propre.rendu) }
        }
        if (reglages.pleinEcran && photoContact != null) return PhotoResolue(null, photoContact, reglages.defaut)
        return null
    }

    // --- Stockage ------------------------------------------------------------------------

    private val _reglages = MutableStateFlow(ReglagesPhotosAppel())
    private val verrou = Mutex()
    @Volatile private var charge = false

    private fun dossier(context: Context) = File(context.applicationContext.filesDir, DOSSIER)

    fun fichier(context: Context, nom: String): File = File(dossier(context), File(nom).name)

    /** Réglages courants ; lus depuis le disque au premier appel. */
    fun reglages(context: Context): StateFlow<ReglagesPhotosAppel> {
        if (!charge) {
            runCatching {
                val f = File(dossier(context), FICHIER_REGLAGES)
                if (f.exists()) {
                    _reglages.value = decoder(f.readText())
                    charge = true
                } else if (dossier(context).exists() || context.applicationContext.filesDir.exists()) {
                    // Pas encore de réglage : rien à relire tant que rien n'est enregistré.
                    charge = true
                }
            }
        }
        return _reglages.asStateFlow()
    }

    private suspend fun modifier(context: Context, transformation: (ReglagesPhotosAppel) -> ReglagesPhotosAppel) =
        withContext(Dispatchers.IO) {
            verrou.withLock {
                reglages(context)
                val nouveau = transformation(_reglages.value)
                runCatching {
                    val d = dossier(context).apply { mkdirs() }
                    val provisoire = File(d, "$FICHIER_REGLAGES.part")
                    provisoire.writeText(encoder(nouveau))
                    if (!provisoire.renameTo(File(d, FICHIER_REGLAGES))) {
                        File(d, FICHIER_REGLAGES).writeText(encoder(nouveau))
                        provisoire.delete()
                    }
                }
                _reglages.value = nouveau
            }
        }

    suspend fun activerPleinEcran(context: Context, oui: Boolean) = modifier(context) { it.copy(pleinEcran = oui) }

    suspend fun changerDefaut(context: Context, rendu: RenduPhoto) = modifier(context) { it.copy(defaut = rendu.borne()) }

    /** Enregistre le réglage d'un correspondant ; l'ancienne photo, si elle change, est effacée. */
    suspend fun enregistrer(context: Context, cle: String, reglage: ReglagePhotoAppel) {
        val ancien = reglages(context).value.parCorrespondant[cle]?.fichier
        modifier(context) { it.copy(parCorrespondant = it.parCorrespondant + (cle to reglage.copy(rendu = reglage.rendu.borne()))) }
        if (ancien != null && ancien != reglage.fichier) effacerFichier(context, ancien)
    }

    suspend fun retirer(context: Context, cle: String) {
        val ancien = reglages(context).value.parCorrespondant[cle]?.fichier
        modifier(context) { it.copy(parCorrespondant = it.parCorrespondant - cle) }
        if (ancien != null) effacerFichier(context, ancien)
    }

    suspend fun effacerFichier(context: Context, nom: String) = withContext(Dispatchers.IO) {
        runCatching { fichier(context, nom).delete() }
        Unit
    }

    /** Copie réduite de l'image choisie ; nom du fichier créé, ou null si l'image est illisible. */
    suspend fun importer(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val image = decoderImage(context, uri) ?: return@runCatching null
            val d = dossier(context).apply { mkdirs() }
            val nom = "${UUID.randomUUID()}.jpg"
            // Écrite à côté puis renommée : une coupure ne laisse jamais une photo à moitié.
            val provisoire = File(d, "$nom.part")
            provisoire.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            if (!provisoire.renameTo(File(d, nom))) {
                provisoire.delete()
                return@runCatching null
            }
            nom
        }.getOrNull()
    }

    private fun decoderImage(context: Context, uri: Uri): Bitmap? {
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
        val image = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = reduction })
        } ?: return null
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
}
