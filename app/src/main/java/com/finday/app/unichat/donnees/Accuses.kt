package com.finday.app.unichat.donnees

import kotlinx.serialization.json.JsonObject

/** Rang des états d'un message sortant : un accusé ne fait jamais reculer l'état. */
internal val RANG_ETAT = mapOf("echec" to -1, "attente" to 0, "envoye" to 1, "remis" to 2, "lu" to 3)

/**
 * Applique un accusé de remise ou de lecture à un message sortant. Le serveur date l'accusé
 * ([quand], champ « le ») : les dates de remise (« remisLe ») et de lecture (« luLe ») sont
 * rangées avec le message pour l'écran de détails. Une lecture sans accusé de remise
 * préalable vaut aussi remise. Une date déjà connue n'est jamais réécrite.
 */
fun appliquerAccuse(message: JsonObject, etat: String, quand: Long): JsonObject {
    var m = message
    if ((RANG_ETAT[etat] ?: 0) > (RANG_ETAT[message.texteOuNul("etat")] ?: 0)) m = m.avec("etat", etat)
    if ((etat == "remis" || etat == "lu") && m.entier("remisLe") == null) m = m.avec("remisLe", quand)
    if (etat == "lu" && m.entier("luLe") == null) m = m.avec("luLe", quand)
    return m
}
