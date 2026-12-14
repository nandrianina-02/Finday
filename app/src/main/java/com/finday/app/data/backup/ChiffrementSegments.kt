package com.finday.app.data.backup

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/*
 * Chiffrement par segments des sauvegardes (mode 2, CDC 16.1, 17). Sous Android,
 * AES-GCM ne rend rien avant doFinal et garde donc tout le texte en mémoire :
 * on découpe le flux en segments de 64 Kio, chiffrés chacun à part.
 *
 * Chaque segment est écrit ainsi :
 *   drapeau     1 octet : 1 pour le dernier segment, 0 sinon
 *   longueur    4 octets (gros-boutiste) : taille du chiffré, étiquette comprise
 *   chiffré     AES-256-GCM du segment, étiquette de 16 octets
 *
 * Le nonce de 12 octets est fait du préfixe aléatoire du fichier (7 octets), du
 * rang du segment (4 octets) et du drapeau « dernier » (1 octet) ; l'en-tête du
 * fichier sert de données associées. Ainsi un segment déplacé, retiré, dupliqué
 * ou faussement marqué comme dernier échoue au déchiffrement, et un fichier
 * tronqué se voit à l'absence de dernier segment. La clé change à chaque
 * fichier (sel tiré au hasard) : un même nonce ne sert jamais deux fois.
 */
internal object ChiffrementSegments {
    const val TAILLE = 64 * 1024
    const val PREFIXE = 7
    const val ETIQUETTE = 16

    fun nonce(prefixe: ByteArray, rang: Int, dernier: Boolean): ByteArray {
        val n = ByteArray(12)
        System.arraycopy(prefixe, 0, n, 0, PREFIXE)
        n[7] = (rang ushr 24).toByte()
        n[8] = (rang ushr 16).toByte()
        n[9] = (rang ushr 8).toByte()
        n[10] = rang.toByte()
        n[11] = if (dernier) 1 else 0
        return n
    }
}

/** Flux chiffrant : n'émet un segment que plein, et le dernier à la fermeture. */
internal class SortieSegments(
    out: OutputStream,
    cle: ByteArray,
    private val prefixe: ByteArray,
    private val donneesAssociees: ByteArray,
) : OutputStream() {

    private val sortie = DataOutputStream(out)
    private val spec = SecretKeySpec(cle, "AES")
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    private val tampon = ByteArray(ChiffrementSegments.TAILLE)
    private var plein = 0
    private var rang = 0
    private var ferme = false

    override fun write(b: Int) {
        if (plein == tampon.size) emettre(false)
        tampon[plein++] = b.toByte()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        var o = off
        var reste = len
        while (reste > 0) {
            // Un tampon plein n'est émis qu'à l'arrivée de la suite : le dernier segment n'est jamais vide sans raison.
            if (plein == tampon.size) emettre(false)
            val n = minOf(reste, tampon.size - plein)
            System.arraycopy(b, o, tampon, plein, n)
            plein += n
            o += n
            reste -= n
        }
    }

    private fun emettre(dernier: Boolean) {
        cipher.init(Cipher.ENCRYPT_MODE, spec, GCMParameterSpec(128, ChiffrementSegments.nonce(prefixe, rang, dernier)))
        cipher.updateAAD(donneesAssociees)
        val chiffre = cipher.doFinal(tampon, 0, plein)
        sortie.writeByte(if (dernier) 1 else 0)
        sortie.writeInt(chiffre.size)
        sortie.write(chiffre)
        rang++
        plein = 0
    }

    // Pas d'émission sur flush : un segment partiel en plein milieu fausserait le découpage.
    override fun flush() = sortie.flush()

    override fun close() {
        if (ferme) return
        ferme = true
        sortie.use { emettre(true) }
    }
}

/** Flux déchiffrant, segment par segment ; tout défaut d'intégrité devient [BackupException.Corrupted]. */
internal class EntreeSegments(
    entree: InputStream,
    cle: ByteArray,
    private val prefixe: ByteArray,
    private val donneesAssociees: ByteArray,
) : InputStream() {

    private val source = DataInputStream(entree)
    private val spec = SecretKeySpec(cle, "AES")
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    private var courant = ByteArray(0)
    private var pos = 0
    private var rang = 0
    private var fini = false

    private fun charger(): Boolean {
        if (fini) return false
        val drapeau = source.read()
        // Fin du fichier avant le dernier segment : sauvegarde tronquée.
        if (drapeau != 0 && drapeau != 1) throw BackupException.Corrupted()
        val longueur = try {
            source.readInt()
        } catch (_: EOFException) {
            throw BackupException.Corrupted()
        }
        if (longueur < ChiffrementSegments.ETIQUETTE || longueur > ChiffrementSegments.TAILLE + ChiffrementSegments.ETIQUETTE) {
            throw BackupException.Corrupted()
        }
        val chiffre = ByteArray(longueur)
        try {
            source.readFully(chiffre)
        } catch (_: EOFException) {
            throw BackupException.Corrupted()
        }
        val dernier = drapeau == 1
        courant = try {
            cipher.init(Cipher.DECRYPT_MODE, spec, GCMParameterSpec(128, ChiffrementSegments.nonce(prefixe, rang, dernier)))
            cipher.updateAAD(donneesAssociees)
            cipher.doFinal(chiffre)
        } catch (_: AEADBadTagException) {
            throw BackupException.Corrupted()
        }
        pos = 0
        rang++
        if (dernier) {
            fini = true
            // Rien ne doit suivre le dernier segment.
            if (source.read() != -1) throw BackupException.Corrupted()
        }
        return true
    }

    override fun read(): Int {
        while (pos >= courant.size) if (!charger()) return -1
        return courant[pos++].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (pos >= courant.size) if (!charger()) return -1
        val n = minOf(len, courant.size - pos)
        System.arraycopy(courant, pos, b, off, n)
        pos += n
        return n
    }

    override fun available(): Int = courant.size - pos

    override fun close() = source.close()
}
