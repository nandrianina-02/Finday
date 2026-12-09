package com.finday.app.unichat

import com.finday.app.unichat.donnees.normaliserTelephone

/*
 * Logique pure des contacts joignables par Internet : tri des suggestions et
 * détection des nouveaux arrivants. Aucune dépendance Android, pour la tester
 * sans téléphone.
 */

/**
 * Dernière date de contact de chaque compte joignable, par identifiant de compte :
 * le plus récent entre le dernier SMS échangé avec l'un de ses numéros
 * ([smsParNumero] : numéro brut, date) et la dernière discussion Internet
 * ([internetParCompte] : identifiant de compte, date).
 */
fun derniersContacts(
    joignables: Collection<ContactInternet>,
    smsParNumero: Collection<Pair<String, Long>>,
    internetParCompte: Map<String, Long>,
): Map<String, Long> {
    val compteParNumero = joignables.associate { it.numero to it.utilisateurId }
    val dates = HashMap<String, Long>()
    fun retenir(compte: String, date: Long) {
        if (date > (dates[compte] ?: 0L)) dates[compte] = date
    }
    for ((brut, date) in smsParNumero) {
        val numero = normaliserTelephone(brut) ?: continue
        compteParNumero[numero]?.let { retenir(it, date) }
    }
    for ((compte, date) in internetParCompte) retenir(compte, date)
    return dates
}

/**
 * Contacts joignables à proposer en tête de « Nouveau message » : les plus
 * récemment contactés d'abord, puis par nom pour départager (et ranger ceux
 * jamais contactés). Un compte qui a plusieurs numéros n'apparaît qu'une fois.
 */
fun suggestionsJoignables(
    joignables: Collection<ContactInternet>,
    dernierContact: Map<String, Long>,
    limite: Int,
): List<ContactInternet> =
    joignables
        .sortedWith(
            compareBy<ContactInternet> { it.numero }
                .thenBy { it.utilisateurId },
        )
        .distinctBy { it.utilisateurId }
        .sortedWith(
            compareByDescending<ContactInternet> { dernierContact[it.utilisateurId] ?: 0L }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.nom }
                .thenBy { it.numero },
        )
        .take(limite.coerceAtLeast(0))

/**
 * Issue d'une comparaison avec ce que l'on connaissait : [aAnnoncer] est ce
 * dont on prévient l'utilisateur, [connusApres] ce qu'il faut retenir pour la
 * prochaine fois (toujours l'ensemble complet, qui ne fait que grandir).
 */
data class Arrivants(val aAnnoncer: List<ContactInternet>, val connusApres: Set<String>)

/** Au-delà, on suppose un remplissage en masse (répertoire relu, restauration) et on se tait. */
const val MAX_ARRIVANTS_ANNONCES = 3

/**
 * Détecte les contacts apparus sur Finday depuis la dernière fois.
 *
 * [connus] vaut null tant qu'aucune découverte n'a été enregistrée : le premier
 * remplissage de la liste n'annonce rien, il sert de point de départ. Un
 * contact n'est annoncé qu'une fois, puisque [connusApres] le contient
 * ensuite pour toujours. Si plus de [maximum] apparaissent d'un coup, rien
 * n'est annoncé : c'est presque sûrement une relecture et non des gens qui
 * viennent de s'inscrire.
 */
fun nouveauxArrivants(
    connus: Set<String>?,
    actuels: Collection<ContactInternet>,
    maximum: Int = MAX_ARRIVANTS_ANNONCES,
): Arrivants {
    val ids = actuels.map { it.utilisateurId }.toSet()
    if (connus == null) return Arrivants(emptyList(), ids)
    val nouveaux = actuels.filter { it.utilisateurId !in connus }.distinctBy { it.utilisateurId }
    val annonces = if (nouveaux.size > maximum) emptyList() else nouveaux
    return Arrivants(annonces, connus + ids)
}
