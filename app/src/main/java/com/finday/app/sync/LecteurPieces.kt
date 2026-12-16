package com.finday.app.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import com.finday.app.unichat.chiffrement.empreinteSha256
import com.finday.app.unichat.chiffrement.versHex
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Images des MMS pour Finday sur le web (FINDAY.md section 16, type `pieces`).
 * Chaque image est réduite (côté long de 1 024 px au plus) et recompressée en
 * JPEG de 100 Kio au plus : le web n'a pas besoin de l'original, et le quota du
 * compte est partagé avec les messages.
 *
 * Réencoder soixante images à chaque passe (toutes les quelques secondes quand
 * Finday est ouverte) coûterait de la batterie : l'image réduite est gardée dans
 * le cache de l'application, sous l'identifiant de la partie MMS, qui ne change
 * jamais pour un message donné. Une passe ne fait alors que comparer des
 * empreintes ; le fichier n'est relu qu'au moment du dépôt.
 */
class LecteurPieces(private val context: Context) {

    /** Image réduite déjà sur disque : dimensions et empreinte de son contenu. */
    private class Info(val largeur: Int, val hauteur: Int, val empreinte: String)

    /** Identifiant de partie vers son image ; [IGNOREE] pour une image illisible ou trop lourde, à ne pas réessayer. */
    private val memoire = java.util.concurrent.ConcurrentHashMap<Long, Info>()

    private val dossier: File get() = File(context.cacheDir, DOSSIER).apply { mkdirs() }

    /** Blocs `pieces` à publier, et nombre d'images publiées par message pour les champs `pj` et `pa`. */
    class Resultat(val blocs: List<BlocClair>, val publiees: Map<String, Int>)

    /** À appeler sous le verrou de la passe : deux lectures simultanées encoderaient deux fois la même image. */
    fun lire(candidats: List<MessageSource>): Resultat {
        val blocs = ArrayList<BlocClair>()
        val publiees = HashMap<String, Int>()
        val vivantes = HashSet<Long>()
        var total = 0
        for (m in candidats) {
            if (total >= FormatBlocs.PIECES_MAX) break
            var rang = 0
            for (partie in m.images.take(FormatBlocs.IMAGES_PAR_MMS)) {
                if (total >= FormatBlocs.PIECES_MAX) break
                vivantes += partie
                val image = info(partie) ?: continue
                val r = rang
                val empreinte = "p" + versHex(empreinteSha256("${m.id}|$r|${image.largeur}|${image.hauteur}|${image.empreinte}".toByteArray())).take(39)
                blocs += BlocDiffere(
                    type = "pieces",
                    bloc = FormatBlocs.nomPiece(m.id, r),
                    priorite = FormatBlocs.prioritePiece(m.date),
                    empreinteFixe = empreinte,
                ) {
                    val octets = runCatching { fichier(partie).readBytes() }.getOrNull()
                    octets?.takeIf { it.isNotEmpty() }?.let { FormatBlocs.jsonPiece(PieceSource(m.id, r, image.largeur, image.hauteur, it)) }
                }
                rang++
                total++
            }
            if (rang > 0) publiees[m.id] = rang
        }
        oublierSauf(vivantes)
        return Resultat(blocs, publiees)
    }

    private fun fichier(partie: Long) = File(dossier, "$partie.jpg")

    private fun marque(partie: Long) = File(dossier, "$partie.x")

    /** Image réduite de la partie : de la mémoire, du disque, ou encodée maintenant ; null si elle ne peut pas être publiée. */
    private fun info(partie: Long): Info? {
        memoire[partie]?.let { return it.takeIf { i -> i !== IGNOREE } }
        val f = fichier(partie)
        if (f.isFile && f.length() > 0) {
            val lue = runCatching { infoDe(f.readBytes()) }.getOrNull()
            if (lue != null) {
                memoire[partie] = lue
                return lue
            }
            f.delete()
        }
        // Déjà essayée sans succès lors d'un processus précédent : on ne réessaie pas à chaque passe.
        if (marque(partie).exists()) {
            memoire[partie] = IGNOREE
            return null
        }
        val jpeg = encoder(partie)
        if (jpeg == null) {
            memoire[partie] = IGNOREE
            runCatching { marque(partie).createNewFile() }
            return null
        }
        val info = infoDe(jpeg) ?: run {
            memoire[partie] = IGNOREE
            return null
        }
        runCatching { f.writeBytes(jpeg) }
        memoire[partie] = info
        return info
    }

    private fun infoDe(jpeg: ByteArray): Info? {
        val bornes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bornes)
        if (bornes.outWidth <= 0 || bornes.outHeight <= 0) return null
        return Info(bornes.outWidth, bornes.outHeight, versHex(empreinteSha256(jpeg)).take(32))
    }

    /** Image d'un MMS reçue ou envoyée, réduite et recompressée ; null si illisible ou trop lourde même très compressée. */
    private fun encoder(partie: Long): ByteArray? = runCatching {
        val u = Uri.parse("content://mms/part/$partie")
        val bornes = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bornes) }
        if (bornes.outWidth <= 0 || bornes.outHeight <= 0) return@runCatching null
        // Sous-échantillonnage par puissance de deux avant la réduction exacte : une photo de 12 Mpx
        // ne doit jamais être chargée entière en mémoire.
        var pas = 1
        while (max(bornes.outWidth, bornes.outHeight) / (pas * 2) >= FormatBlocs.PIECE_COTE_MAX) pas *= 2
        val brut = context.contentResolver.openInputStream(u)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = pas })
        } ?: return@runCatching null
        val echelle = minOf(1f, FormatBlocs.PIECE_COTE_MAX.toFloat() / max(brut.width, brut.height))
        val reduit = if (echelle < 1f) {
            Bitmap.createScaledBitmap(brut, max(1, (brut.width * echelle).roundToInt()), max(1, (brut.height * echelle).roundToInt()), true)
        } else {
            brut
        }
        if (reduit !== brut) brut.recycle()
        // Le JPEG n'a pas de transparence : un PNG transparent deviendrait noir sans ce fond blanc.
        val opaque = if (reduit.hasAlpha()) {
            val fond = Bitmap.createBitmap(reduit.width, reduit.height, Bitmap.Config.ARGB_8888)
            Canvas(fond).apply {
                drawColor(Color.WHITE)
                drawBitmap(reduit, 0f, 0f, null)
            }
            reduit.recycle()
            fond
        } else {
            reduit
        }
        try {
            // La qualité baisse jusqu'à tenir sous la borne ; une image qui n'y parvient pas est laissée de côté.
            QUALITES.firstNotNullOfOrNull { q ->
                val flux = ByteArrayOutputStream()
                opaque.compress(Bitmap.CompressFormat.JPEG, q, flux)
                flux.toByteArray().takeIf { it.size <= FormatBlocs.PIECE_OCTETS_MAX }
            }
        } finally {
            opaque.recycle()
        }
    }.getOrNull()

    /** Les images sorties de la fenêtre (MMS plus ancien, supprimé) quittent la mémoire et le disque. */
    private fun oublierSauf(vivantes: Set<Long>) {
        memoire.keys.retainAll(vivantes)
        runCatching {
            dossier.listFiles()?.forEach { f ->
                val partie = f.name.substringBefore('.').toLongOrNull()
                if (partie == null || partie !in vivantes) f.delete()
            }
        }
    }

    /** Déconnexion ou synchronisation coupée : plus rien à garder. */
    fun oublierTout() {
        memoire.clear()
        runCatching { File(context.cacheDir, DOSSIER).deleteRecursively() }
    }

    private companion object {
        const val DOSSIER = "finday_pieces"
        val QUALITES = listOf(85, 75, 65, 55, 45, 35)
        val IGNOREE = Info(0, 0, "")
    }
}
