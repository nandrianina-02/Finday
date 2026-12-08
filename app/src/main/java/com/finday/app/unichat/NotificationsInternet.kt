package com.finday.app.unichat

import com.finday.app.core.util.PhoneNumbers
import com.finday.app.ui.messages.numeroRattache
import kotlin.math.abs

/**
 * Notifications des messages Internet : la partie pure (identifiants, clés, adresse
 * d'ouverture), sans Android, pour la tester telle quelle. Les actions de la
 * notification (répondre, marquer comme lu) sont traitées par [InternetActionReceiver].
 */
object NotificationsInternet {
    const val ACTION_REPONDRE = "com.finday.app.action.INTERNET_REPONDRE"
    const val ACTION_LU = "com.finday.app.action.INTERNET_LU"
    const val EXTRA_UTILISATEUR = "internet_utilisateur"
    const val EXTRA_GROUPE = "internet_groupe"
    const val KEY_REPONSE = "reponse_internet"

    /** Une notification par discussion : « g:<groupe> » ou « d:<correspondant> ». */
    fun cleDiscussion(utilisateurId: String, groupeId: String?): String =
        if (groupeId != null) "g:$groupeId" else "d:$utilisateurId"

    /** Stable par discussion (les suivants remplacent la précédente), hors des plages d'identifiants de NotificationIds. */
    fun identifiant(discussion: String): Int = 2_000_000 + abs(discussion.hashCode() % 1_000_000)

    /** Un code de requête par action d'une même notification, sinon Android confond les PendingIntent. */
    fun codeRequete(discussion: String, action: Int): Int = identifiant(discussion) * 4 + action

    /**
     * Adresse sous laquelle la conversation s'ouvre : le fil SMS fusionné si le
     * correspondant a un numéro (le plus récent s'il en a deux), sinon l'adresse
     * interne du compte. Même règle que la liste des conversations.
     */
    fun adresseOuverture(utilisateurId: String, numeros: List<String>, dateSmsParCle: Map<String, Long>): String =
        if (numeros.isEmpty()) AdresseInterne.compte(utilisateurId) else numeroRattache(numeros, dateSmsParCle)

    /** Texte saisi dans la réponse directe : sans espaces autour, null s'il est vide. */
    fun texteReponse(saisie: CharSequence?): String? = saisie?.toString()?.trim()?.takeIf { it.isNotEmpty() }

    /** Clé du numéro, pour retrouver la date de son dernier SMS. */
    fun cleNumero(numero: String): String = PhoneNumbers.key(numero)
}
