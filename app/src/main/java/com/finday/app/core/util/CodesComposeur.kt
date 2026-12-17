package com.finday.app.core.util

/** Ce que représente une saisie du pavé de numérotation. */
sealed interface CodeComposeur {
    /** `*#06#` : identifiants de l'appareil (IMEI, MEID). */
    data object Imei : CodeComposeur

    /** `*#*#<code>#*#*` : code secret transmis aux applications du téléphone (menus de test, d'information). */
    data class Secret(val code: String) : CodeComposeur

    /** Code propre au fabricant (Samsung `*#0*#`, `*#1234#`…), que seul son composeur connaît. */
    data class Fabricant(val code: String) : CodeComposeur

    /** Code du réseau (USSD, services supplémentaires comme `**21*numéro#`) : envoyé comme aujourd'hui. */
    data object Reseau : CodeComposeur

    /** Numéro à appeler. */
    data object Numero : CodeComposeur
}

/**
 * Classe une saisie du pavé, comme les composeurs du système. Partie pure, testée.
 *
 * La difficulté est de séparer les codes d'appareil (à garder sur le téléphone) des
 * codes du réseau (à envoyer à l'opérateur) : les deux commencent souvent par `*#`.
 * La norme 3GPP TS 22.030 fixe la forme des services supplémentaires : un préfixe
 * (`*`, `#`, `*#`, `**`, `##`), un code de service de 2 ou 3 chiffres connus, puis `#`.
 * `*#21#` (état du renvoi d'appel) est donc du réseau, alors que `*#1234#` ou `*#0*#`,
 * qui ne correspondent à aucun service, sont des codes de fabricant.
 */
object CodesComposeur {
    private val SECRET = Regex("""^\*#\*#([0-9]{1,20})#\*#\*$""")
    private val INTERROGATION = Regex("""^\*#([0-9*]{1,20})#$""")

    /** Codes de service de la norme (Annexe B de 22.030), plus les codes courants des opérateurs. */
    private val SERVICES = setOf(
        // Identification : présentation et restriction du numéro.
        "30", "31", "76", "77", "300",
        // Renvois d'appel.
        "21", "67", "61", "62", "002", "004",
        // Signal d'appel, rappel automatique, déviation.
        "43", "37", "96",
        // Restrictions d'appel.
        "33", "331", "332", "35", "351", "330", "333", "353",
    )

    fun classer(saisie: String): CodeComposeur {
        val s = saisie.trim()
        if (s.isEmpty()) return CodeComposeur.Numero
        if (s == "*#06#") return CodeComposeur.Imei
        SECRET.matchEntire(s)?.let { return CodeComposeur.Secret(it.groupValues[1]) }
        INTERROGATION.matchEntire(s)?.let { m ->
            val interieur = m.groupValues[1]
            // `*#21#` : interrogation d'un service du réseau ; `*#21*11#` aussi (avec classe de service).
            val service = interieur.substringBefore('*')
            if (service in SERVICES) return CodeComposeur.Reseau
            return CodeComposeur.Fabricant(s)
        }
        // USSD (`*123#`), services (`**21*numéro#`, `##002#`), présentation par appel (`*31#numéro`).
        if (s.startsWith("*") || s.startsWith("#")) return CodeComposeur.Reseau
        return CodeComposeur.Numero
    }

    /**
     * Codes reconnus pendant la frappe, sans appuyer sur Appeler, comme sur les composeurs
     * du système : ils ne sortent pas du téléphone, rien ne part par erreur.
     */
    fun immediat(saisie: String): Boolean = when (classer(saisie)) {
        CodeComposeur.Imei, is CodeComposeur.Secret -> true
        else -> false
    }

    /**
     * Une saisie qui ne doit pas entrer dans les numéros récents ni dans le journal : tout
     * code (appareil ou réseau). Un code réseau peut porter un numéro ou un code de recharge.
     */
    fun estCode(saisie: String): Boolean = classer(saisie) != CodeComposeur.Numero
}
