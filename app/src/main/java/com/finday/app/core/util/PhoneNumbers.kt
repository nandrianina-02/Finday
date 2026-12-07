package com.finday.app.core.util

/**
 * Outils sur les numéros, sans dépendance Android pour rester testables.
 *
 * Le rapprochement se fait sur les neuf derniers chiffres : à Madagascar
 * « 034 12 345 67 » et « +261 34 12 345 67 » désignent la même ligne, et ce
 * suffixe reste assez long pour ne pas confondre deux abonnés ailleurs.
 */
object PhoneNumbers {

    private const val SUFFIX = 9

    /** Clé de rapprochement d'une adresse (numéro ou expéditeur alphanumérique). */
    fun key(address: String?): String {
        if (address.isNullOrBlank()) return ""
        if (isAlphanumeric(address)) return address.trim().lowercase()
        val digits = address.filter { it.isDigit() }
        return if (digits.length > SUFFIX) digits.takeLast(SUFFIX) else digits
    }

    fun same(a: String?, b: String?): Boolean {
        val ka = key(a)
        return ka.isNotEmpty() && ka == key(b)
    }

    /** Expéditeur comme « MVola », « ORANGE » ou « Airtel » : jamais un numéro joignable. */
    fun isAlphanumeric(address: String?): Boolean =
        !address.isNullOrBlank() && address.any { it.isLetter() }

    /** Numéro court d'opérateur ou de service (« 321 », « 20402 »). */
    fun isShortCode(address: String?): Boolean {
        if (address.isNullOrBlank() || isAlphanumeric(address)) return false
        val digits = address.filter { it.isDigit() }
        return digits.isNotEmpty() && digits.length <= 6 && !address.trim().startsWith("+")
    }

    /** Préfixe de l'adresse interne d'un compte Internet sans numéro connu (« unichat:<utilisateurId> »). */
    const val INTERNAL_ACCOUNT = "unichat:"

    /** Préfixe de l'adresse interne d'un groupe Internet (« groupe:<id> »). */
    const val INTERNAL_GROUP = "groupe:"

    /**
     * Adresse interne de la messagerie Internet : ce n'est pas un numéro, elle
     * ne doit jamais atteindre un envoi de SMS, un appel ou un blocage.
     */
    fun isInternal(address: String?): Boolean =
        address != null && (address.startsWith(INTERNAL_ACCOUNT) || address.startsWith(INTERNAL_GROUP))

    /** Peut-on rappeler ou répondre à cette adresse ? */
    fun isDialable(address: String?): Boolean =
        !address.isNullOrBlank() && !isInternal(address) && !isAlphanumeric(address) && address.any { it.isDigit() }

    /** Code USSD ou MMI : commence par * ou #, se termine par #. */
    fun isUssd(input: String?): Boolean {
        if (input.isNullOrBlank()) return false
        val s = input.trim()
        return (s.startsWith("*") || s.startsWith("#")) && s.endsWith("#") && s.length >= 3
    }

    /** Ne garde que ce qu'on peut composer : chiffres, +, *, #, virgule et point-virgule. */
    fun sanitizeDialString(input: String): String =
        input.filter { it.isDigit() || it in "+*#,;" }

    /**
     * Mise en forme lisible, sans bibliothèque externe : regroupe les chiffres
     * par deux après l'indicatif. Le format exact du pays est appliqué par
     * Android quand il est disponible ; ceci sert de repli.
     */
    fun pretty(number: String?): String {
        if (number.isNullOrBlank() || isAlphanumeric(number)) return number.orEmpty()
        val n = number.trim()
        if (isShortCode(n) || isUssd(n)) return n
        val digits = n.filter { it.isDigit() }
        if (n.startsWith("+261") && digits.length == 12) {
            val local = digits.drop(3)
            return "+261 ${local.substring(0, 2)} ${local.substring(2, 4)} ${local.substring(4, 7)} ${local.substring(7)}"
        }
        if (!n.startsWith("+") && digits.length == 10 && digits.startsWith("0")) {
            return "${digits.substring(0, 3)} ${digits.substring(3, 5)} ${digits.substring(5, 8)} ${digits.substring(8)}"
        }
        return n
    }

    /** Initiale affichée dans un avatar ; vide pour un numéro (icône à la place). */
    fun initial(name: String?): String {
        val t = name?.trim().orEmpty()
        val c = t.firstOrNull { it.isLetter() } ?: return ""
        if (t.first().isDigit() || t.first() == '+') return ""
        return c.uppercaseChar().toString()
    }
}
