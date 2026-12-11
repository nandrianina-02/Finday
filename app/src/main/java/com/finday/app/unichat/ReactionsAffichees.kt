package com.finday.app.unichat

/**
 * Caractère d'une réaction pour l'affichage. Finday envoie le caractère lui-même ;
 * d'anciennes versions du web envoyaient un nom (REACTIONS, packages/shared), que
 * l'on traduit ici. Les caractères sont écrits par leur point de code.
 */
object ReactionsAffichees {
    private fun car(vararg points: Int): String = buildString { points.forEach { appendCodePoint(it) } }

    private val PAR_NOM = mapOf(
        "pouce" to car(0x1F44D),
        "coeur" to car(0x2764, 0xFE0F),
        "rire" to car(0x1F602),
        "bravo" to car(0x1F44F),
        "triste" to car(0x1F622),
        "merci" to car(0x1F64F),
    )

    fun caractere(code: String): String = PAR_NOM[code] ?: code
}
