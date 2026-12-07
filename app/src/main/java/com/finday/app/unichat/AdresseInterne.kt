package com.finday.app.unichat

import com.finday.app.core.util.PhoneNumbers

/**
 * Adresses internes de la messagerie Internet. L'interface ne connaît les
 * conversations que par une « adresse » (un numéro pour les SMS) : un compte
 * sans numéro et un groupe reçoivent une adresse qui n'est pas composable,
 * pour qu'aucun chemin SMS (envoi, appel, blocage) ne la prenne pour un numéro.
 */
object AdresseInterne {
    fun compte(utilisateurId: String): String = PhoneNumbers.INTERNAL_ACCOUNT + utilisateurId

    fun groupe(groupeId: String): String = PhoneNumbers.INTERNAL_GROUP + groupeId

    /** Identifiant du compte, si l'adresse est celle d'un compte sans numéro. */
    fun idCompte(adresse: String?): String? =
        adresse?.takeIf { it.startsWith(PhoneNumbers.INTERNAL_ACCOUNT) }?.removePrefix(PhoneNumbers.INTERNAL_ACCOUNT)?.takeIf { it.isNotEmpty() }

    /** Identifiant du groupe, si l'adresse est celle d'un groupe Internet. */
    fun idGroupe(adresse: String?): String? =
        adresse?.takeIf { it.startsWith(PhoneNumbers.INTERNAL_GROUP) }?.removePrefix(PhoneNumbers.INTERNAL_GROUP)?.takeIf { it.isNotEmpty() }
}
