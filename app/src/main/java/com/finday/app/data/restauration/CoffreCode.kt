package com.finday.app.data.restauration

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Ce qui chiffre la sauvegarde en ligne, gardé sur ce téléphone pour que la
 * sauvegarde quotidienne puisse chiffrer sans rien redemander : la clé du
 * coffre de restauration (nouveau mode), ou l'ancien code de 20 caractères
 * (sauvegardes activées avant le code à 6 chiffres). Le code à 6 chiffres,
 * lui, n'est jamais gardé. L'une et l'autre sont chiffrés par une clé
 * du Keystore Android, comme le jeton de session (voir Coffre) : une copie des
 * préférences ne livre qu'un texte illisible, et la clé ne quitte jamais le
 * téléphone. Sur un nouveau téléphone il n'y a donc rien ici, ce qui est
 * voulu : la sauvegarde automatique n'y démarre qu'après restauration ou
 * création d'un nouveau code, jamais en écrasant d'office la copie en ligne.
 */
class CoffreCode(contexte: Context) {

    private val preferences = contexte.applicationContext.getSharedPreferences(FICHIER, Context.MODE_PRIVATE)

    private fun magasin(): KeyStore = KeyStore.getInstance(MAGASIN).apply { load(null) }

    private fun cle(): SecretKey {
        (magasin().getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generateur = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, MAGASIN)
        generateur.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generateur.generateKey()
    }

    private fun lireBrut(nom: String): ByteArray? {
        val texte = preferences.getString(nom, null) ?: return null
        return runCatching {
            val octets = Base64.decode(texte, Base64.NO_WRAP)
            val chiffre = Cipher.getInstance(TRANSFORMATION)
            chiffre.init(Cipher.DECRYPT_MODE, cle(), GCMParameterSpec(128, octets, 0, IV))
            chiffre.doFinal(octets, IV, octets.size - IV)
        }.getOrNull()
    }

    /** Commit plutôt qu'apply : sans ce qui chiffre, pas de sauvegarde lisible. */
    private fun ecrireBrut(nom: String, valeur: ByteArray): Boolean = runCatching {
        val chiffre = Cipher.getInstance(TRANSFORMATION)
        chiffre.init(Cipher.ENCRYPT_MODE, cle())
        val iv = chiffre.iv
        check(iv.size == IV)
        val octets = iv + chiffre.doFinal(valeur)
        preferences.edit().putString(nom, Base64.encodeToString(octets, Base64.NO_WRAP)).commit()
    }.getOrDefault(false)

    /** L'ancien code de 20 caractères, ou null s'il n'y en a pas ou s'il ne se lit plus (clé du Keystore perdue). */
    @Synchronized
    fun lire(): String? = lireBrut(CLE_CODE)?.let { CodeRestauration.normaliser(String(it, Charsets.UTF_8)) }

    @Synchronized
    fun ecrire(code: String): Boolean = ecrireBrut(CLE_CODE, code.toByteArray(Charsets.UTF_8))

    @Synchronized
    fun effacer() {
        preferences.edit().remove(CLE_CODE).commit()
    }

    /** La clé du coffre de restauration, ou null s'il n'y en a pas ou si elle ne se lit plus. */
    @Synchronized
    fun lireCle(): ByteArray? = lireBrut(CLE_SAUVEGARDE)?.takeIf { it.size == CleSauvegarde.TAILLE }

    @Synchronized
    fun ecrireCle(cle: ByteArray): Boolean = ecrireBrut(CLE_SAUVEGARDE, cle)

    @Synchronized
    fun effacerCle() {
        preferences.edit().remove(CLE_SAUVEGARDE).commit()
    }

    private companion object {
        const val FICHIER = "restauration_coffre"
        const val CLE_CODE = "code"
        const val CLE_SAUVEGARDE = "cle"
        const val MAGASIN = "AndroidKeyStore"
        const val ALIAS = "finday_code_restauration"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV = 12
    }
}
