package com.finday.app.data.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/*
 * Format du fichier de sauvegarde Finday (CDC 16.1), extension .fdy :
 *
 *   « FDY1 »              4 octets, en-tête magique (ASCII)
 *   mode                  1 octet : 0 = clair, 1 = chiffré par mot de passe
 *   en clair :            JSON compressé en gzip
 *   chiffré :             sel (16 octets), IV (12 octets),
 *                         vérificateur (32 octets), puis AES-256-GCM
 *                         du JSON compressé
 *
 * La clé vient de PBKDF2WithHmacSHA256 (210 000 itérations) sur le mot de
 * passe et le sel ; 512 bits sont dérivés : les 256 premiers forment la clé
 * AES, les 256 suivants le vérificateur. Celui-ci distingue un mauvais mot
 * de passe (vérificateur différent) d'un fichier abîmé (étiquette GCM
 * invalide alors que le mot de passe est bon).
 *
 * Le mot de passe n'est conservé nulle part : perdu, il ne peut pas être
 * retrouvé, et le fichier reste illisible.
 */

@Serializable
data class BackupFile(
    /**
     * 1 : SMS, appels, réglages ; 2 : MMS en plus ; 3 : messages Internet en plus. Un
     * fichier plus ancien se relit tel quel (le champ absent prend sa valeur par défaut),
     * et un fichier plus récent se relit en ignorant ce qu'il ajoute (ignoreUnknownKeys).
     */
    val version: Int = 3,
    val createdAt: Long,
    /** Modèle de l'appareil seulement : aucun identifiant matériel. */
    val device: String,
    val sms: List<BackupSms> = emptyList(),
    val calls: List<BackupCall> = emptyList(),
    val settings: Map<String, String> = emptyMap(),
    val finday: BackupFinday? = null,
    val mms: List<BackupMms> = emptyList(),
    val internet: BackupInternet? = null,
    /** Discussions Internet gardées de comptes qui ne sont pas connectés : une entrée par compte, rangée dans sa propre base à la restauration. */
    val internetAnciens: List<BackupInternet> = emptyList(),
)

/**
 * Messages de la messagerie Internet (discussions à deux et groupes), déjà en clair
 * sur le téléphone : le fichier les protège par le même chiffrement par mot de passe
 * que le reste. Chaque message garde la forme du web (JSON), comme dans la base locale,
 * pour qu'aucun champ ne se perde. [compte] est l'identifiant du compte qui les a
 * écrits : ils ne se rangent que dans la base de ce compte.
 */
@Serializable
data class BackupInternet(
    val compte: String,
    val messages: List<JsonObject> = emptyList(),
)

/** Adresse d'un MMS avec son rôle : 137 expéditeur, 151 destinataire, 130 copie. */
@Serializable
data class BackupMmsAddress(val address: String, val type: Int)

/**
 * Pièce d'un MMS. Le texte et la présentation SMIL sont gardés en clair ;
 * les médias sont encodés en base64 dans [data].
 */
@Serializable
data class BackupMmsPart(
    val contentType: String,
    val name: String? = null,
    val contentLocation: String? = null,
    val contentId: String? = null,
    val charset: Int = 0,
    val text: String? = null,
    val data: String? = null,
)

/** MMS téléchargé ou envoyé (CDC 16.1) ; les avis non téléchargés ne sont pas sauvegardés. */
@Serializable
data class BackupMms(
    /** Boîte du fournisseur Telephony.Mms (1 reçu, 2 envoyé...). */
    val box: Int,
    /** Date en millisecondes. */
    val date: Long,
    val read: Boolean = true,
    val subject: String? = null,
    /** Type de PDU d'origine (132 reçu, 128 envoyé). */
    val messageType: Int = 132,
    val addresses: List<BackupMmsAddress> = emptyList(),
    val parts: List<BackupMmsPart> = emptyList(),
) {
    /**
     * Clé de doublon : date, premier interlocuteur, nombre de pièces et
     * texte. Elle se calcule aussi sur un MMS déjà présent sans relire ses
     * médias, ce qui garde la restauration rapide.
     */
    fun dedupKey(firstAddressKey: String): String =
        "$date|$firstAddressKey|${parts.size}|${parts.mapNotNull { it.text }.joinToString("|").hashCode()}"
}

@Serializable
data class BackupSms(
    val address: String,
    val body: String,
    val date: Long,
    val dateSent: Long = 0L,
    /** Type du fournisseur Telephony.Sms (1 reçu, 2 envoyé, 5 échoué...). */
    val type: Int,
    val read: Boolean = true,
    val subId: Int = -1,
)

@Serializable
data class BackupCall(
    val number: String,
    val date: Long,
    val duration: Long,
    /** Type du fournisseur CallLog.Calls. */
    val type: Int,
)

@Serializable
data class BackupQuickReply(val kind: String, val text: String, val position: Int)

@Serializable
data class BackupBlock(val key: String, val display: String, val addedAt: Long)

/**
 * Données propres à Finday. Épingles et archives sont rattachées aux
 * adresses des interlocuteurs : l'identifiant de conversation d'Android
 * change d'un appareil à l'autre.
 */
@Serializable
data class BackupFinday(
    val quickReplies: List<BackupQuickReply> = emptyList(),
    val spamWords: List<String> = emptyList(),
    val localBlocks: List<BackupBlock> = emptyList(),
    val senderCategories: Map<String, String> = emptyMap(),
    val pinned: List<List<String>> = emptyList(),
    val archived: List<List<String>> = emptyList(),
    val chatStyles: List<BackupChatStyle> = emptyList(),
)

/** Style propre à une discussion, retrouvée par ses destinataires. Les photos ne sont pas incluses. */
@Serializable
data class BackupChatStyle(val addresses: List<String>, val style: String)

/** Erreurs de lecture, distinguées pour un message clair (CDC 23). */
sealed class BackupException(message: String) : Exception(message) {
    class NotABackup : BackupException("not-a-backup")
    class PasswordRequired : BackupException("password-required")
    class WrongPassword : BackupException("wrong-password")
    class Corrupted : BackupException("corrupted")
}

object BackupCodec {

    private val MAGIC = byteArrayOf('F'.code.toByte(), 'D'.code.toByte(), 'Y'.code.toByte(), '1'.code.toByte())
    private const val ITERATIONS = 210_000
    private const val SALT = 16
    private const val IV = 12
    private const val VERIFIER = 32

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    /**
     * Encode en mémoire. Une sauvegarde de plusieurs dizaines de milliers de
     * SMS tient en quelques mégaoctets une fois compressée : la simplicité
     * l'emporte sur un traitement en flux.
     */
    fun encode(file: BackupFile, password: String?): ByteArray {
        val brut = json.encodeToString(BackupFile.serializer(), file).toByteArray(Charsets.UTF_8)
        val compresse = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(brut) } }.toByteArray()
        val out = ByteArrayOutputStream()
        out.write(MAGIC)
        if (password.isNullOrEmpty()) {
            out.write(0)
            out.write(compresse)
        } else {
            val alea = SecureRandom()
            val sel = ByteArray(SALT).also(alea::nextBytes)
            val iv = ByteArray(IV).also(alea::nextBytes)
            val (cle, verif) = derive(password, sel)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(cle, "AES"), GCMParameterSpec(128, iv))
            out.write(1)
            out.write(sel)
            out.write(iv)
            out.write(verif)
            out.write(cipher.doFinal(compresse))
        }
        return out.toByteArray()
    }

    /** Le fichier est-il chiffré ? Lève [BackupException.NotABackup] si ce n'est pas une sauvegarde Finday. */
    fun isEncrypted(bytes: ByteArray): Boolean {
        if (bytes.size < 5 || !bytes.copyOfRange(0, 4).contentEquals(MAGIC)) throw BackupException.NotABackup()
        return when (bytes[4].toInt()) {
            0 -> false
            1 -> true
            else -> throw BackupException.Corrupted()
        }
    }

    fun decode(bytes: ByteArray, password: String?): BackupFile {
        val chiffre = isEncrypted(bytes)
        val compresse = if (!chiffre) {
            bytes.copyOfRange(5, bytes.size)
        } else {
            if (password.isNullOrEmpty()) throw BackupException.PasswordRequired()
            val debut = 5 + SALT + IV + VERIFIER
            if (bytes.size <= debut) throw BackupException.Corrupted()
            val sel = bytes.copyOfRange(5, 5 + SALT)
            val iv = bytes.copyOfRange(5 + SALT, 5 + SALT + IV)
            val verifAttendu = bytes.copyOfRange(5 + SALT + IV, debut)
            val (cle, verif) = derive(password, sel)
            if (!MessageDigest.isEqual(verif, verifAttendu)) throw BackupException.WrongPassword()
            try {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(cle, "AES"), GCMParameterSpec(128, iv))
                cipher.doFinal(bytes, debut, bytes.size - debut)
            } catch (_: AEADBadTagException) {
                throw BackupException.Corrupted()
            }
        }
        return try {
            val texte = GZIPInputStream(ByteArrayInputStream(compresse)).use { it.readBytes() }.toString(Charsets.UTF_8)
            json.decodeFromString(BackupFile.serializer(), texte)
        } catch (e: BackupException) {
            throw e
        } catch (_: Exception) {
            throw BackupException.Corrupted()
        }
    }

    private fun derive(password: String, salt: ByteArray): Pair<ByteArray, ByteArray> {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 512)
        val bits = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return bits.copyOfRange(0, 32) to bits.copyOfRange(32, 64)
    }
}
