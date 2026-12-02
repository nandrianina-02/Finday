package com.finday.app.core.util

/** Opérateur d'un numéro malgache. */
enum class Operator(val label: String) {
    YAS("Yas"),
    ORANGE("Orange"),
    AIRTEL("Airtel"),
    BIP("Bip"),
    FIXE("Fixe"),
}

/**
 * Reconnaissance de l'opérateur d'après le préfixe du numéro, utile pour
 * savoir si un appel ou un SMS sera « entre opérateurs » (souvent plus
 * cher). Seuls les numéros malgaches sont reconnus ; pour les autres, null.
 * Le numéro peut avoir été porté chez un autre opérateur : l'indication reste
 * celle du préfixe d'origine.
 */
object Operators {

    /** Numéro national à 10 chiffres (« 0341234567 »), ou null s'il n'est pas malgache. */
    fun national(number: String?): String? {
        if (number.isNullOrBlank() || PhoneNumbers.isAlphanumeric(number)) return null
        val n = number.trim()
        val digits = n.filter { it.isDigit() }
        return when {
            n.startsWith("+261") && digits.length == 12 -> "0" + digits.drop(3)
            n.startsWith("00261") && digits.length == 14 -> "0" + digits.drop(5)
            digits.startsWith("261") && digits.length == 12 && !n.startsWith("0") -> "0" + digits.drop(3)
            digits.length == 10 && digits.startsWith("0") -> digits
            else -> null
        }
    }

    fun of(number: String?): Operator? {
        val nat = national(number) ?: return null
        return when (nat.substring(0, 3)) {
            "034", "038" -> Operator.YAS
            "032", "037" -> Operator.ORANGE
            "033" -> Operator.AIRTEL
            "039" -> Operator.BIP
            "020" -> Operator.FIXE
            else -> null
        }
    }

    /**
     * Opérateur d'une carte SIM d'après son nom affiché par Android
     * (« Telma », « YAS », « Orange MG », « Airtel »).
     */
    fun ofCarrierName(name: String?): Operator? {
        val n = name?.lowercase() ?: return null
        return when {
            "telma" in n || "yas" in n -> Operator.YAS
            "orange" in n -> Operator.ORANGE
            "airtel" in n -> Operator.AIRTEL
            "bip" in n || "blueline" in n -> Operator.BIP
            else -> null
        }
    }
}
