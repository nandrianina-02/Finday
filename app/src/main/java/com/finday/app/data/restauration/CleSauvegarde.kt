package com.finday.app.data.restauration

import java.security.SecureRandom
import java.util.Base64

/**
 * La clé aléatoire qui chiffre la sauvegarde en ligne (mode 3 de
 * BackupCodec). Tirée sur le téléphone à l'activation ; elle ne change plus
 * ensuite, même quand la personne change de code : seul le code qui l'ouvre
 * sur le serveur change. Elle voyage en base64 « URL » sans remplissage,
 * la forme attendue par le serveur (43 caractères).
 */
object CleSauvegarde {

    const val TAILLE = 32

    fun generer(hasard: SecureRandom = SecureRandom()): ByteArray = ByteArray(TAILLE).also(hasard::nextBytes)

    fun versTexte(cle: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(cle)

    /** La clé décodée, ou null si le texte n'est pas une clé de 32 octets. */
    fun depuisTexte(texte: String): ByteArray? =
        runCatching { Base64.getUrlDecoder().decode(texte.trim()) }.getOrNull()?.takeIf { it.size == TAILLE }
}
