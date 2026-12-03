package com.finday.app.data.recharge

import com.finday.app.core.util.Operator

/**
 * Règles pures de la recharge par carte à gratter, testées hors appareil.
 * Le code lu n'est jamais conservé ni journalisé (CDC 17) : il ne vit que
 * le temps de composer la demande USSD.
 */
object RechargeCode {

    /** Longueur admise d'un code de recharge imprimé (les cartes vont de 12 à 16 chiffres). */
    val LONGUEUR = 10..20

    /**
     * Code de recharge dans le texte lu : la plus longue suite de chiffres,
     * groupes séparés par une espace ou un tiret compris (« 1234 5678 9012 34 »).
     * Null si aucune suite n'a une longueur plausible.
     */
    fun extract(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val suites = Regex("""\d(?:[\d]|[ \-](?=\d))*""").findAll(text)
            .map { m -> m.value.filter { it.isDigit() } }
            .filter { it.length in LONGUEUR }
            .toList()
        return suites.maxByOrNull { it.length }
    }

    /**
     * Un format valide contient « {code} » et n'a que des chiffres, * et # :
     * soit un code USSD (« #321*{code}# », « *888*{code}# »), soit un numéro
     * appelé suivi du code (« 202{code} » chez Orange, recharge par appel).
     */
    fun isValidTemplate(template: String?): Boolean {
        val t = template?.trim().orEmpty()
        val reste = t.replace("{code}", "")
        return "{code}" in t && reste.isNotEmpty() && reste.all { it.isDigit() || it == '*' || it == '#' } &&
            (isUssd(t) || reste.all { it.isDigit() })
    }

    /** Code USSD (réponse lue par Finday) plutôt que numéro à appeler. */
    fun isUssd(template: String): Boolean {
        val t = template.trim()
        return (t.startsWith("*") || t.startsWith("#")) && t.endsWith("#")
    }

    fun ussd(template: String, code: String): String = template.trim().replace("{code}", code)

    /** Opérateur nommé sur la carte, d'après le texte lu en entier (« YAS », « Telma », « orange », « airtel »). */
    fun brandOf(text: String?): Operator? {
        val t = text?.lowercase() ?: return null
        return when {
            "airtel" in t -> Operator.AIRTEL
            "orange" in t -> Operator.ORANGE
            "telma" in t || Regex("""\byas\b""").containsMatchIn(t) -> Operator.YAS
            else -> null
        }
    }
}

/**
 * Lecture stable : un code n'est retenu qu'après avoir été lu à l'identique
 * plusieurs fois de suite. Comme la recharge part dès la lecture, c'est la
 * protection contre un chiffre mal lu sur une image floue.
 */
class StableReading(private val required: Int = 3) {
    private var dernier: String? = null
    private var compte = 0

    /** Retourne le code une fois confirmé, sinon null. */
    fun offer(code: String?): String? {
        if (code == null) return null
        if (code == dernier) compte++ else {
            dernier = code
            compte = 1
        }
        return if (compte >= required) code else null
    }

    fun reset() {
        dernier = null
        compte = 0
    }
}
