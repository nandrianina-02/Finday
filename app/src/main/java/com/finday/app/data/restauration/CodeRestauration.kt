package com.finday.app.data.restauration

import java.security.SecureRandom

/**
 * Le code de restauration des discussions : 20 caractères tirés d'un alphabet
 * de 32 (base32 sans 0, O, 1 ni I), soit 100 bits de hasard, affichés par
 * groupes de quatre : ABCD-EFGH-JKLM-NPQR-STUV.
 *
 * Pourquoi pas un code à 6 chiffres, plus simple à retenir : la sauvegarde
 * est déposée chez Google, hors de notre contrôle, et Finday n'a aucun serveur
 * capable de limiter les essais (c'est ce que font les messageries qui se
 * contentent d'un PIN : un coffre matériel côté serveur bloque après quelques
 * tentatives). Ici, quiconque obtient le fichier (compte Google compromis,
 * copie du Drive) peut essayer les codes hors ligne, sans limite. Un million
 * de PIN se parcourent en quelques heures sur une carte graphique, même avec
 * 210 000 itérations de PBKDF2. Toute la résistance doit donc venir du code
 * lui-même : 100 bits rendent cette recherche hors de portée.
 *
 * Les caractères confondables (0/O, 1/I) sont absents de l'alphabet : un code
 * recopié à la main ne peut pas être mal relu sur ces lettres-là.
 *
 * Ce code n'est plus créé : le serveur UniChat limite désormais les essais
 * (coffre de restauration, voir CodeCoffre et CoffreServeur), ce qui rend sûr
 * un code à 6 chiffres. Il reste lu pour les sauvegardes faites avant, que
 * leurs propriétaires doivent pouvoir restaurer.
 */
object CodeRestauration {

    /** 32 symboles : A à Z sans I ni O, puis 2 à 9. */
    const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    const val LONGUEUR = 20
    private const val GROUPE = 4

    /** Un nouveau code, sans séparateurs. */
    fun generer(hasard: SecureRandom = SecureRandom()): String =
        buildString(LONGUEUR) { repeat(LONGUEUR) { append(ALPHABET[hasard.nextInt(ALPHABET.length)]) } }

    /** Forme affichée et proposée au gestionnaire de mots de passe : groupes de quatre séparés par des tirets. */
    fun afficher(code: String): String = code.chunked(GROUPE).joinToString("-")

    /**
     * Ramène une saisie à la forme canonique, ou rend null si ce n'est pas un
     * code complet. Tolérante : minuscules, espaces, tirets, points et retours
     * à la ligne (copier-coller depuis une note) sont acceptés.
     */
    fun normaliser(saisie: String): String? {
        val nettoye = saisie.uppercase()
            .filterNot { it.isWhitespace() || it == '-' || it == '.' || it == '_' }
        if (nettoye.length != LONGUEUR) return null
        if (nettoye.any { it !in ALPHABET }) return null
        return nettoye
    }

    /** Nombre de caractères utiles déjà saisis, pour guider la saisie (« 12 / 20 »). */
    fun caracteresUtiles(saisie: String): Int = saisie.uppercase().count { it in ALPHABET }
}
