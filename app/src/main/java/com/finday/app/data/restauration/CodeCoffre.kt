package com.finday.app.data.restauration

/**
 * Le code à 6 chiffres du coffre de restauration (docs/FINDAY.md §14 du dépôt
 * UniChat). Seul, un tel code ne protégerait rien : un million de valeurs se
 * parcourent hors ligne en quelques minutes (voir CodeRestauration). Ici il ne
 * protège pas le fichier lui-même : il ouvre, sur le serveur UniChat, la clé
 * aléatoire qui chiffre la sauvegarde, et le serveur efface cette clé au
 * dixième mauvais code. Le code n'est jamais gardé sur le téléphone.
 */
object CodeCoffre {

    const val LONGUEUR = 6

    /** Essais accordés par le serveur avant d'effacer la clé. */
    const val ESSAIS = 10

    enum class Refus {
        /** Pas exactement six chiffres. */
        FORMAT,

        /** Répétition, suite ou motif : parmi les premiers codes qu'on essaie. */
        FACILE,

        /** La seconde saisie ne reprend pas la première. */
        DIFFERENTS,
    }

    /**
     * Code trop facile à deviner : six chiffres identiques, suite croissante ou
     * décroissante (123456, 987654), motif répété (121212, 123123), paires
     * (112233). Avec dix essais seulement, écarter ces codes-là suffit à rendre
     * le hasard efficace. Même règle que le serveur (codeCoffreFaible,
     * packages/shared/src/finday.ts), qui refuse aussi ces codes.
     */
    fun faible(code: String): Boolean {
        if (!formatValide(code)) return true
        val c = code.map { it - '0' }
        val ecarts = (1 until c.size).map { c[it] - c[it - 1] }
        if (ecarts.all { it == 0 }) return true
        if (ecarts.all { it == 1 } || ecarts.all { it == -1 }) return true
        if (code.take(2).repeat(3) == code || code.take(3).repeat(2) == code) return true
        if (c[0] == c[1] && c[2] == c[3] && c[4] == c[5]) return true
        return false
    }

    /** Chiffres ASCII seulement : un chiffre arabe-indien saisi par un clavier exotique serait refusé par le serveur. */
    fun formatValide(code: String): Boolean = code.length == LONGUEUR && code.all { it in '0'..'9' }

    /** Contrôle du choix d'un code saisi deux fois ; null s'il peut être enregistré. */
    fun verifier(premier: String, second: String): Refus? = when {
        !formatValide(premier) -> Refus.FORMAT
        faible(premier) -> Refus.FACILE
        premier != second -> Refus.DIFFERENTS
        else -> null
    }
}
