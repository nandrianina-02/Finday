package com.finday.app.unichat

/*
 * Logique pure des actions sur un message Internet (réponse, réaction,
 * modification) : sans Android ni réseau, pour être testée seule.
 */

/** Délai pendant lequel l'auteur peut modifier un message (identique à celui des autres appareils, CDC 14.3). */
const val DELAI_MODIFICATION_MS = 15 * 60 * 1000L

/** Taille maximale de l'extrait cité, alignée sur LIMITE_EXTRAIT du serveur UniChat. */
const val LIMITE_EXTRAIT = 200

/** Message cité en réponse : identifiant, compte de l'auteur et début du texte. */
data class CitationInternet(val id: String, val de: String, val extrait: String)

/** Une réaction regroupée : son caractère, le nombre de personnes qui l'ont posée, et si l'une d'elles est moi. */
data class GroupeReaction(val code: String, val nombre: Int, val mienne: Boolean)

/**
 * Vrai tant que l'auteur peut encore modifier son message. Un message écrit
 * avec une horloge en avance (date dans le futur) reste modifiable.
 */
fun modifiableDansLeDelai(dateMessage: Long, maintenant: Long): Boolean =
    maintenant - dateMessage <= DELAI_MODIFICATION_MS

/**
 * Regroupe les réactions d'un message (compte -> caractère) par caractère.
 * Les plus fréquentes viennent d'abord, à égalité l'ordre d'apparition est
 * conservé ; une valeur vide ou nulle (réaction retirée) est ignorée.
 */
fun regrouperReactions(reactions: Map<String, String?>, moi: String): List<GroupeReaction> {
    val comptes = LinkedHashMap<String, Int>()
    var mienne: String? = null
    for ((compte, code) in reactions) {
        if (code.isNullOrEmpty()) continue
        comptes[code] = (comptes[code] ?: 0) + 1
        if (compte == moi) mienne = code
    }
    return comptes.entries
        .map { GroupeReaction(it.key, it.value, it.key == mienne) }
        .sortedByDescending { it.nombre }
}

/**
 * Extrait d'un texte pour une citation : espaces et sauts de ligne ramenés à
 * un seul espace, coupé à [limite] caractères sans scinder une paire de
 * substituts (un caractère hors du plan de base ne doit pas être tronqué).
 */
fun extraitCitation(texte: String, limite: Int = LIMITE_EXTRAIT): String {
    val propre = texte.trim().replace(Regex("\\s+"), " ")
    if (propre.length <= limite) return propre
    var fin = limite
    if (Character.isHighSurrogate(propre[fin - 1]) && Character.isLowSurrogate(propre[fin])) fin--
    return propre.substring(0, fin).trimEnd()
}
