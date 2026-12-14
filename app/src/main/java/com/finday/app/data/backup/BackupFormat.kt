package com.finday.app.data.backup

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/*
 * Format du fichier de sauvegarde Finday (CDC 16.1), extension .fdy :
 *
 *   « FDY1 »              4 octets, en-tête magique (ASCII)
 *   mode                  1 octet : 0 = clair, 1 ou 2 = chiffré par mot de passe,
 *                         3 = chiffré par la clé du coffre de restauration
 *   en clair :            JSON compressé en gzip
 *   mode 1, chiffré :     sel (16 octets), IV (12 octets),
 *                         vérificateur (32 octets), puis AES-256-GCM
 *                         du JSON compressé, d'un seul tenant
 *   mode 2, chiffré :     sel (16 octets), préfixe de nonce (7 octets),
 *     par segments        vérificateur (32 octets), puis le JSON compressé
 *                         découpé en segments de 64 Kio, chacun chiffré à
 *                         part en AES-256-GCM (voir ChiffrementSegments.kt)
 *   mode 3, clé :         IV (12 octets), vérificateur (32 octets), puis
 *                         AES-256-GCM du JSON compressé, l'en-tête entier en
 *                         données associées (sauvegarde en ligne seulement)
 *
 * Le mode 1 oblige à tenir tout le fichier en mémoire (AES-GCM ne rend rien
 * avant la fin sous Android) : une sauvegarde de centaines de photos faisait
 * manquer de mémoire un téléphone modeste. Les sauvegardes locales chiffrées
 * s'écrivent donc désormais en mode 2 ; le mode 1 reste lu, et sert encore à
 * la sauvegarde en ligne des discussions (petite, et relue par des appareils
 * qui n'auraient pas encore cette version).
 *
 * La clé vient de PBKDF2WithHmacSHA256 (210 000 itérations) sur le mot de
 * passe et le sel ; 512 bits sont dérivés : les 256 premiers forment la clé
 * AES, les 256 suivants le vérificateur. Celui-ci distingue un mauvais mot
 * de passe (vérificateur différent) d'un fichier abîmé (étiquette GCM
 * invalide alors que le mot de passe est bon). Le JSON lui-même n'a pas changé :
 * une sauvegarde en clair écrite en flux se relit par les versions précédentes.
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

/**
 * Ce qui chiffre la sauvegarde en ligne. [Code] : l'ancien code de 20
 * caractères, que les sauvegardes déjà faites gardent ; [Cle] : la clé
 * aléatoire du coffre de restauration, gardée par le serveur derrière le
 * code à 6 chiffres.
 */
sealed interface ProtectionEnLigne {
    data class Code(val code: String) : ProtectionEnLigne

    class Cle(val cle: ByteArray) : ProtectionEnLigne
}

/** Erreurs de lecture, distinguées pour un message clair (CDC 23). */
sealed class BackupException(message: String) : Exception(message) {
    class NotABackup : BackupException("not-a-backup")
    class PasswordRequired : BackupException("password-required")
    class WrongPassword : BackupException("wrong-password")
    class Corrupted : BackupException("corrupted")

    /** Fichier du mode 3 : il s'ouvre avec la clé du coffre de restauration, pas avec un mot de passe. */
    class CleRequise : BackupException("key-required")
}

object BackupCodec {

    private val MAGIC = byteArrayOf('F'.code.toByte(), 'D'.code.toByte(), 'Y'.code.toByte(), '1'.code.toByte())
    private const val ITERATIONS = 210_000
    private const val SALT = 16
    private const val IV = 12
    private const val VERIFIER = 32

    private const val MODE_CLAIR = 0
    private const val MODE_GCM = 1
    private const val MODE_SEGMENTS = 2
    private const val MODE_CLE = 3
    private const val TAILLE_CLE = 32

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    /**
     * Encode en mémoire, en mode 1 : réservé aux petits contenus (sauvegarde en
     * ligne des discussions), relisibles par toutes les versions de Finday. La
     * sauvegarde locale passe par [ouvrirEcriture].
     */
    fun encode(file: BackupFile, password: String?): ByteArray {
        val brut = json.encodeToString(BackupFile.serializer(), file).toByteArray(Charsets.UTF_8)
        val compresse = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(brut) } }.toByteArray()
        val out = ByteArrayOutputStream()
        out.write(MAGIC)
        if (password.isNullOrEmpty()) {
            out.write(MODE_CLAIR)
            out.write(compresse)
        } else {
            val alea = SecureRandom()
            val sel = ByteArray(SALT).also(alea::nextBytes)
            val iv = ByteArray(IV).also(alea::nextBytes)
            val (cle, verif) = derive(password, sel)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(cle, "AES"), GCMParameterSpec(128, iv))
            out.write(MODE_GCM)
            out.write(sel)
            out.write(iv)
            out.write(verif)
            out.write(cipher.doFinal(compresse))
        }
        return out.toByteArray()
    }

    /**
     * Écrit l'en-tête dans [out] et rend le flux où écrire le JSON : compressé,
     * et chiffré par segments (mode 2) si [password] est donné. Rien n'est tenu
     * en mémoire au-delà d'un segment. Fermer le flux rendu termine le fichier
     * (fin de la compression, dernier segment) et ferme [out].
     */
    fun ouvrirEcriture(out: OutputStream, password: String?): OutputStream {
        out.write(MAGIC)
        val cible = if (password.isNullOrEmpty()) {
            out.write(MODE_CLAIR)
            out
        } else {
            val alea = SecureRandom()
            val sel = ByteArray(SALT).also(alea::nextBytes)
            val prefixe = ByteArray(ChiffrementSegments.PREFIXE).also(alea::nextBytes)
            val (cle, verif) = derive(password, sel)
            val entete = MAGIC + byteArrayOf(MODE_SEGMENTS.toByte()) + sel + prefixe
            out.write(entete, MAGIC.size, entete.size - MAGIC.size)
            out.write(verif)
            SortieSegments(out, cle, prefixe, entete)
        }
        return BufferedOutputStream(GZIPOutputStream(cible, 16 * 1024), 64 * 1024)
    }

    /** Le fichier est-il chiffré ? Lève [BackupException.NotABackup] si ce n'est pas une sauvegarde Finday. */
    fun isEncrypted(bytes: ByteArray): Boolean {
        if (bytes.size < 5 || !bytes.copyOfRange(0, 4).contentEquals(MAGIC)) throw BackupException.NotABackup()
        return when (bytes[4].toInt()) {
            MODE_CLAIR -> false
            MODE_GCM, MODE_SEGMENTS, MODE_CLE -> true
            else -> throw BackupException.Corrupted()
        }
    }

    /** Vrai pour un fichier du mode 3, chiffré par la clé du coffre de restauration. */
    fun protegeParCle(bytes: ByteArray): Boolean =
        bytes.size >= 5 && bytes.copyOfRange(0, 4).contentEquals(MAGIC) && bytes[4].toInt() == MODE_CLE

    /**
     * Mode 3 : la sauvegarde en ligne chiffrée par la clé aléatoire de 32 octets
     * du coffre de restauration. Pas de PBKDF2 : la clé a déjà 256 bits de
     * hasard, l'étirer ne protégerait rien et coûterait une seconde sur un
     * téléphone modeste. Deux sous-clés en sont tirées par HMAC : l'une
     * chiffre, l'autre forme le vérificateur, qui distingue une mauvaise clé
     * (celle d'un autre compte retrouvée dans Block Store, coffre remplacé
     * depuis) d'un fichier abîmé. L'en-tête est lié au contenu (données
     * associées) : on ne peut pas le modifier sans que la lecture échoue.
     */
    fun encodeAvecCle(file: BackupFile, cle: ByteArray): ByteArray {
        require(cle.size == TAILLE_CLE)
        val brut = json.encodeToString(BackupFile.serializer(), file).toByteArray(Charsets.UTF_8)
        val compresse = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(brut) } }.toByteArray()
        val iv = ByteArray(IV).also(SecureRandom()::nextBytes)
        val (chiffrement, verif) = sousCles(cle)
        val entete = MAGIC + byteArrayOf(MODE_CLE.toByte()) + iv + verif
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(chiffrement, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(entete)
        return entete + cipher.doFinal(compresse)
    }

    /**
     * Lit un fichier du mode 3. Une autre clé lève [BackupException.WrongPassword],
     * un fichier d'un autre mode [BackupException.PasswordRequired] (ancien
     * code de 20 caractères), un contenu abîmé [BackupException.Corrupted].
     */
    fun decodeAvecCle(bytes: ByteArray, cle: ByteArray): BackupFile {
        if (!isEncrypted(bytes)) throw BackupException.PasswordRequired()
        if (bytes[4].toInt() != MODE_CLE) throw BackupException.PasswordRequired()
        val tete = 5 + IV + VERIFIER
        if (bytes.size <= tete || cle.size != TAILLE_CLE) throw BackupException.Corrupted()
        val iv = bytes.copyOfRange(5, 5 + IV)
        val verifAttendu = bytes.copyOfRange(5 + IV, tete)
        val (chiffrement, verif) = sousCles(cle)
        if (!MessageDigest.isEqual(verif, verifAttendu)) throw BackupException.WrongPassword()
        val compresse = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(chiffrement, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(bytes, 0, tete)
            cipher.doFinal(bytes, tete, bytes.size - tete)
        } catch (_: AEADBadTagException) {
            throw BackupException.Corrupted()
        }
        return try {
            GZIPInputStream(ByteArrayInputStream(compresse)).use { json.decodeFromString(BackupFile.serializer(), it.readBytes().toString(Charsets.UTF_8)) }
        } catch (_: Exception) {
            throw BackupException.Corrupted()
        }
    }

    /** La sauvegarde en ligne, chiffrée selon [protection]. */
    fun encodeEnLigne(file: BackupFile, protection: ProtectionEnLigne): ByteArray = when (protection) {
        is ProtectionEnLigne.Code -> encode(file, protection.code)
        is ProtectionEnLigne.Cle -> encodeAvecCle(file, protection.cle)
    }

    fun decodeEnLigne(bytes: ByteArray, protection: ProtectionEnLigne): BackupFile = when (protection) {
        is ProtectionEnLigne.Code -> decode(bytes, protection.code)
        is ProtectionEnLigne.Cle -> decodeAvecCle(bytes, protection.cle)
    }

    private fun sousCles(cle: ByteArray): Pair<ByteArray, ByteArray> {
        fun hmac(etiquette: String): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(cle, "HmacSHA256"))
            return mac.doFinal(etiquette.toByteArray(Charsets.UTF_8))
        }
        return hmac("Finday-sauvegarde-chiffrement-v1") to hmac("Finday-sauvegarde-verificateur-v1")
    }

    fun decode(bytes: ByteArray, password: String?): BackupFile = lire(ByteArrayInputStream(bytes), password)

    /**
     * Lit une sauvegarde depuis un flux, quel que soit son mode. Avec [surMms],
     * les MMS lui sont remis un par un au fil de la lecture et ne sont pas gardés
     * dans le résultat (sa liste [BackupFile.mms] reste vide) : leurs médias ne
     * sont jamais tous en mémoire à la fois.
     */
    @OptIn(ExperimentalSerializationApi::class)
    fun lire(entree: InputStream, password: String?, surMms: ((BackupMms) -> Unit)? = null): BackupFile {
        val donnees = ouvrirLecture(entree, password)
        return try {
            GZIPInputStream(donnees, 16 * 1024).use { json.decodeFromStream(LectureFichier(surMms), it) }
        } catch (e: BackupException) {
            throw e
        } catch (e: ErreurRappel) {
            // L'erreur vient de celui qui range les MMS, pas du fichier : elle remonte telle quelle.
            throw e.cause ?: e
        } catch (_: Exception) {
            throw BackupException.Corrupted()
        }
    }

    /** Vérifie l'en-tête (et le mot de passe) et rend le flux du JSON compressé. */
    private fun ouvrirLecture(entree: InputStream, password: String?): InputStream {
        val d = DataInputStream(entree)
        val tete = lireExactement(d, 5, BackupException.NotABackup())
        val chiffre = isEncrypted(tete)
        if (!chiffre) return entree
        // Sauvegarde en ligne du nouveau mode : aucun mot de passe ne l'ouvre, il lui faut la clé du coffre.
        if (tete[4].toInt() == MODE_CLE) throw BackupException.CleRequise()
        if (password.isNullOrEmpty()) throw BackupException.PasswordRequired()
        val sel = lireExactement(d, SALT)
        return when (tete[4].toInt()) {
            MODE_GCM -> {
                val iv = lireExactement(d, IV)
                val verifAttendu = lireExactement(d, VERIFIER)
                val (cle, verif) = derive(password, sel)
                if (!MessageDigest.isEqual(verif, verifAttendu)) throw BackupException.WrongPassword()
                // Ancien format d'un seul tenant : il ne peut être déchiffré qu'entier.
                val reste = entree.readBytes()
                if (reste.isEmpty()) throw BackupException.Corrupted()
                try {
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(cle, "AES"), GCMParameterSpec(128, iv))
                    ByteArrayInputStream(cipher.doFinal(reste))
                } catch (_: AEADBadTagException) {
                    throw BackupException.Corrupted()
                }
            }
            else -> {
                val prefixe = lireExactement(d, ChiffrementSegments.PREFIXE)
                val verifAttendu = lireExactement(d, VERIFIER)
                val (cle, verif) = derive(password, sel)
                if (!MessageDigest.isEqual(verif, verifAttendu)) throw BackupException.WrongPassword()
                EntreeSegments(entree, cle, prefixe, MAGIC + byteArrayOf(MODE_SEGMENTS.toByte()) + sel + prefixe)
            }
        }
    }

    private fun lireExactement(d: DataInputStream, n: Int, siTronque: BackupException = BackupException.Corrupted()): ByteArray {
        val b = ByteArray(n)
        try {
            d.readFully(b)
        } catch (_: EOFException) {
            throw siTronque
        }
        return b
    }

    private fun derive(password: String, salt: ByteArray): Pair<ByteArray, ByteArray> {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 512)
        val bits = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return bits.copyOfRange(0, 32) to bits.copyOfRange(32, 64)
    }
}

/** Erreur levée par le destinataire des MMS pendant la lecture, à ne pas confondre avec un fichier abîmé. */
private class ErreurRappel(cause: Throwable) : RuntimeException(cause)

/**
 * Lecture de [BackupFile] champ par champ, pour pouvoir remettre les MMS un à
 * un à [surMms] au lieu de les garder tous. Les champs inconnus (fichier d'une
 * version plus récente) sont ignorés par [BackupCodec.json] ; les champs absents
 * gardent leur valeur par défaut, comme avec le sérialiseur généré.
 */
private class LectureFichier(private val surMms: ((BackupMms) -> Unit)?) : DeserializationStrategy<BackupFile> {

    override val descriptor: SerialDescriptor = BackupFile.serializer().descriptor

    override fun deserialize(decoder: Decoder): BackupFile {
        val d = descriptor
        val c = decoder.beginStructure(d)
        var f = BackupFile(createdAt = 0L, device = "")
        var createdAt: Long? = null
        var device: String? = null
        while (true) {
            val i = c.decodeElementIndex(d)
            if (i == CompositeDecoder.DECODE_DONE) break
            when (d.getElementName(i)) {
                "version" -> f = f.copy(version = c.decodeIntElement(d, i))
                "createdAt" -> createdAt = c.decodeLongElement(d, i)
                "device" -> device = c.decodeStringElement(d, i)
                "sms" -> f = f.copy(sms = c.decodeSerializableElement(d, i, ListSerializer(BackupSms.serializer())))
                "calls" -> f = f.copy(calls = c.decodeSerializableElement(d, i, ListSerializer(BackupCall.serializer())))
                "settings" -> f = f.copy(settings = c.decodeSerializableElement(d, i, MapSerializer(String.serializer(), String.serializer())))
                "finday" -> f = f.copy(finday = c.decodeSerializableElement(d, i, BackupFinday.serializer().nullable))
                "mms" -> {
                    val rappel = surMms
                    if (rappel == null) {
                        f = f.copy(mms = c.decodeSerializableElement(d, i, ListSerializer(BackupMms.serializer())))
                    } else {
                        c.decodeSerializableElement(d, i, MmsUnParUn(rappel))
                    }
                }
                "internet" -> f = f.copy(internet = c.decodeSerializableElement(d, i, BackupInternet.serializer().nullable))
                "internetAnciens" -> f = f.copy(internetAnciens = c.decodeSerializableElement(d, i, ListSerializer(BackupInternet.serializer())))
                else -> throw SerializationException("champ inattendu")
            }
        }
        c.endStructure(d)
        if (createdAt == null || device == null) throw SerializationException("en-tête incomplet")
        return f.copy(createdAt = createdAt, device = device)
    }
}

/** Liste de MMS lue élément par élément : chacun est remis au destinataire puis oublié. */
private class MmsUnParUn(private val surMms: (BackupMms) -> Unit) : DeserializationStrategy<List<BackupMms>> {

    override val descriptor: SerialDescriptor = ListSerializer(BackupMms.serializer()).descriptor

    override fun deserialize(decoder: Decoder): List<BackupMms> {
        val c = decoder.beginStructure(descriptor)
        while (true) {
            val i = c.decodeElementIndex(descriptor)
            if (i == CompositeDecoder.DECODE_DONE) break
            val mms = c.decodeSerializableElement(descriptor, i, BackupMms.serializer())
            try {
                surMms(mms)
            } catch (e: Exception) {
                throw ErreurRappel(e)
            }
        }
        c.endStructure(descriptor)
        return emptyList()
    }
}
