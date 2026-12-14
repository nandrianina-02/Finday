package com.finday.app.data.backup

import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.builtins.serializer
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64

/**
 * Un MMS à écrire : [mms] sans les médias, et pour chaque pièce de même rang de
 * quoi ouvrir son média (null pour une pièce de texte). Le média n'est lu qu'au
 * moment de l'écrire, puis oublié.
 */
class MmsAEcrire(val mms: BackupMms, val medias: List<(() -> InputStream?)?>)

/**
 * Écriture du JSON d'une sauvegarde au fil de l'eau (CDC 16.1) : chaque élément
 * est écrit dès qu'il est lu, et un média de MMS passe de sa source au fichier en
 * base64 par petits morceaux. Avant, tout le fichier était construit en mémoire
 * (chaque photo en base64, puis le JSON entier en une chaîne), ce qui faisait
 * manquer de mémoire un téléphone modeste dès quelques centaines de photos.
 *
 * Le JSON produit est celui de [BackupFile] : une sauvegarde écrite ainsi se
 * relit par [BackupCodec.lire] comme par le sérialiseur généré, y compris dans
 * les versions précédentes de Finday.
 */
class EcrivainSauvegarde(private val sortie: OutputStream) {

    private val json = BackupCodec.json
    private var premierChamp = true

    private fun ecrire(texte: String) = sortie.write(texte.toByteArray(Charsets.UTF_8))

    private fun cle(nom: String) {
        ecrire(if (premierChamp) "{" else ",")
        premierChamp = false
        ecrire(json.encodeToString(String.serializer(), nom))
        ecrire(":")
    }

    fun entete(createdAt: Long, device: String, version: Int = BackupFile(createdAt = 0L, device = "").version) {
        cle("version")
        ecrire(version.toString())
        cle("createdAt")
        ecrire(createdAt.toString())
        cle("device")
        ecrire(json.encodeToString(String.serializer(), device))
    }

    fun <T> champ(nom: String, serializer: SerializationStrategy<T>, valeur: T) {
        cle(nom)
        ecrire(json.encodeToString(serializer, valeur))
    }

    /** Liste écrite élément par élément, à mesure que [remplir] les fournit ; rend leur nombre. */
    fun <T> liste(nom: String, serializer: SerializationStrategy<T>, remplir: ((T) -> Unit) -> Unit): Int {
        cle(nom)
        ecrire("[")
        var n = 0
        remplir { e ->
            if (n > 0) ecrire(",")
            ecrire(json.encodeToString(serializer, e))
            n++
        }
        ecrire("]")
        return n
    }

    /** Liste des MMS, médias compris ; rend leur nombre. */
    fun listeMms(remplir: ((MmsAEcrire) -> Unit) -> Unit): Int {
        cle("mms")
        ecrire("[")
        var n = 0
        remplir { m ->
            if (n > 0) ecrire(",")
            ecrireMms(m)
            n++
        }
        ecrire("]")
        return n
    }

    private fun ecrireMms(m: MmsAEcrire) {
        // La tête (boîte, date, adresses…) contient toujours « box » et « date » : on rouvre l'objet pour y ajouter les pièces.
        val tete = json.encodeToString(BackupMms.serializer(), m.mms.copy(parts = emptyList()))
        ecrire(tete.dropLast(1))
        ecrire(",\"parts\":[")
        m.mms.parts.forEachIndexed { i, piece ->
            if (i > 0) ecrire(",")
            val sansDonnees = json.encodeToString(BackupMmsPart.serializer(), piece.copy(data = null))
            // Média illisible : la pièce est gardée sans données, comme avant.
            val flux = m.medias.getOrNull(i)?.let { ouvrir -> runCatching { ouvrir() }.getOrNull() }
            if (flux == null) {
                ecrire(sansDonnees)
            } else {
                flux.use {
                    ecrire(sansDonnees.dropLast(1))
                    ecrire(",\"data\":\"")
                    copierEnBase64(it)
                    ecrire("\"}")
                }
            }
        }
        ecrire("]}")
    }

    /**
     * Copie en base64 sans tenir le média en mémoire. Une lecture qui échoue en
     * cours de route tronque ce média mais laisse un JSON valide : la sauvegarde
     * du reste n'est pas perdue. Une erreur d'écriture, elle, remonte.
     */
    private fun copierEnBase64(source: InputStream) {
        val encodeur = Base64.getEncoder().wrap(SansFermeture(sortie))
        val tampon = ByteArray(48 * 1024)
        while (true) {
            val n = try {
                source.read(tampon)
            } catch (_: IOException) {
                -1
            }
            if (n < 0) break
            encodeur.write(tampon, 0, n)
        }
        // Fermer l'encodeur écrit le bourrage final sans fermer la sortie.
        encodeur.close()
    }

    fun terminer() {
        if (premierChamp) ecrire("{")
        ecrire("}")
        sortie.flush()
    }

    /** L'encodeur base64 ferme son flux à la fin : la sortie, elle, sert encore. */
    private class SansFermeture(out: OutputStream) : FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun close() = out.flush()
    }
}
