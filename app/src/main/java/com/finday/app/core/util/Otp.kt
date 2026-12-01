package com.finday.app.core.util

/**
 * Détection des codes à usage unique (CDC 7). Le code détecté sert seulement
 * à l'affichage d'un bouton « Copier » : il n'est jamais journalisé (CDC 17).
 */
object Otp {

    private val motsCles = listOf(
        "code", "otp", "verification", "vérification", "verify", "pin",
        "mot de passe", "password", "passcode", "confirmation", "confirmer",
        "authentification", "authentication", "kaody", "validation", "sécurité",
        "securite", "security", "connexion", "login",
    )

    // 4 à 8 chiffres, éventuellement coupés en deux par un espace ou un tiret (« 123-456 »).
    private val candidat = Regex("""(?<![\d.,])(\d{3,4}[\s-]\d{3,4}|\d{4,8})(?![\d.,]*\s?(?:ar\b|ariary|mga\b|fmg\b|%|€|\$|eur\b|usd\b|mb\b|mo\b|go\b|gb\b|min\b|minutes|sms\b|h\b))""", RegexOption.IGNORE_CASE)

    /** Retourne le code sans séparateur, ou null si le message n'en porte pas. */
    fun extract(body: String?): String? {
        if (body.isNullOrBlank()) return null
        val bas = body.lowercase()
        if (motsCles.none { bas.contains(it) }) return null
        val trouves = candidat.findAll(body).map { it.value.filter(Char::isDigit) }
            .filter { it.length in 4..8 }
            .toList()
        if (trouves.isEmpty()) return null
        // On écarte ce qui ressemble à une année ou à un montant rond quand
        // un autre candidat existe : « Votre code 4821 expire en 2026 ».
        val probables = trouves.filterNot { it.length == 4 && it.startsWith("20") && it.toInt() in 2000..2099 }
        return (probables.ifEmpty { trouves }).first()
    }
}
