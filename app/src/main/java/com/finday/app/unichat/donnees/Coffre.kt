package com.finday.app.unichat.donnees

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import com.finday.app.core.log.Journal
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Ce que le coffre répond à une lecture du jeton. La distinction compte : un jeton
 * « illisible pour l'instant » (Keystore pas prêt avant le premier déverrouillage, au
 * réveil par Firebase, après une mise à jour) ne doit jamais être pris pour « aucun
 * compte », sans quoi Finday oublie une session pourtant valable.
 */
sealed interface LectureJeton {
    /** Aucun jeton enregistré : l'appareil n'a pas de compte. */
    data object Absent : LectureJeton

    data class Present(val jeton: String) : LectureJeton

    /** Un jeton existe mais ne se lit pas maintenant : transitoire, on réessaie plus tard. */
    data object Illisible : LectureJeton

    /** La clé du Keystore est définitivement perdue : seule une nouvelle connexion répare. */
    data object Perdu : LectureJeton
}

/** Où vit le jeton de session : le coffre en vrai, une simple variable dans les tests. */
interface StockageJeton {
    fun lecture(): LectureJeton
    fun ecrire(jeton: String?)

    fun lire(): String? = (lecture() as? LectureJeton.Present)?.jeton
}

/**
 * Le jeton de session, chiffré par une clé du Keystore Android : la clé ne
 * sort jamais du matériel sécurisé du téléphone, et une copie des
 * préférences (sauvegarde, accès root) ne livre qu'un texte illisible.
 *
 * Le coffre n'efface jamais le jeton de lui-même : un échec de lecture ne
 * prouve pas que le jeton soit perdu, et le compte ne doit se détacher que par
 * une déconnexion manuelle.
 */
class Coffre(private val contexte: Context) : StockageJeton {
    private val preferences by lazy { contexte.getSharedPreferences("unichat_coffre", Context.MODE_PRIVATE) }

    /** Jeton renouvelé que le Keystore n'a pas pu chiffrer : gardé en mémoire, réécrit dès que possible. */
    private var enMemoire: String? = null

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

    @Synchronized
    override fun lecture(): LectureJeton {
        enMemoire?.let { memoire ->
            // Le Keystore répond peut-être de nouveau : on tente de ranger le jeton en attente.
            if (ecrireChiffre(memoire)) enMemoire = null
            return LectureJeton.Present(memoire)
        }
        var derniere: LectureJeton = LectureJeton.Illisible
        repeat(TENTATIVES) { essai ->
            derniere = lireUneFois()
            if (derniere is LectureJeton.Present || derniere is LectureJeton.Absent) return derniere
            if (essai < TENTATIVES - 1) Thread.sleep(DELAI_ENTRE_TENTATIVES)
        }
        Journal.event("internet_coffre", if (derniere is LectureJeton.Perdu) "cle_perdue" else "illisible")
        return derniere
    }

    private fun lireUneFois(): LectureJeton {
        val brut: String? = try {
            preferences.getString(CLE_JETON, null)
        } catch (e: Exception) {
            // Stockage pas encore déverrouillé : le jeton existe peut-être, on ne peut rien en dire.
            return LectureJeton.Illisible
        }
        if (brut == null) return LectureJeton.Absent
        return try {
            val cle = (magasin().getKey(ALIAS, null) as? SecretKey) ?: return LectureJeton.Perdu
            val octets = Base64.decode(brut, Base64.NO_WRAP)
            val chiffre = Cipher.getInstance(TRANSFORMATION)
            chiffre.init(Cipher.DECRYPT_MODE, cle, GCMParameterSpec(128, octets, 0, TAILLE_IV))
            LectureJeton.Present(String(chiffre.doFinal(octets, TAILLE_IV, octets.size - TAILLE_IV), Charsets.UTF_8))
        } catch (e: KeyPermanentlyInvalidatedException) {
            LectureJeton.Perdu
        } catch (e: Exception) {
            LectureJeton.Illisible
        }
    }

    private fun ecrireChiffre(jeton: String): Boolean = try {
        val chiffre = Cipher.getInstance(TRANSFORMATION)
        chiffre.init(Cipher.ENCRYPT_MODE, cle())
        val octets = chiffre.iv + chiffre.doFinal(jeton.toByteArray(Charsets.UTF_8))
        // commit plutôt qu'apply : un jeton renouvelé perdu à la fermeture de l'appli ferme la session.
        preferences.edit().putString(CLE_JETON, Base64.encodeToString(octets, Base64.NO_WRAP)).commit()
    } catch (e: Exception) {
        false
    }

    @Synchronized
    override fun ecrire(jeton: String?) {
        if (jeton == null) {
            enMemoire = null
            runCatching { preferences.edit().remove(CLE_JETON).commit() }
            return
        }
        if (ecrireChiffre(jeton)) {
            enMemoire = null
        } else {
            // Perdre un jeton renouvelé fermerait la session : on le garde en mémoire et on réessaie à la lecture suivante.
            enMemoire = jeton
            Journal.event("internet_coffre", "ecriture_differee")
        }
    }

    private companion object {
        const val MAGASIN = "AndroidKeyStore"
        const val ALIAS = "unichat-session"
        const val CLE_JETON = "jeton"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAILLE_IV = 12
        const val TENTATIVES = 4
        const val DELAI_ENTRE_TENTATIVES = 120L
    }
}
