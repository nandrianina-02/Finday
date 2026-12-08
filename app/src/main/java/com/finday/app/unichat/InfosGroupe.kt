package com.finday.app.unichat

import com.finday.app.unichat.donnees.texte
import com.finday.app.unichat.donnees.texteOuNul
import com.finday.app.unichat.donnees.vrai
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** Un membre d'un groupe, tel que le serveur le décrit. */
data class MembreGroupe(val id: String, val nom: String, val pseudo: String?, val admin: Boolean, val estSoi: Boolean)

/** Ce que l'écran « Infos du groupe » montre : le groupe dans la forme du web, réduit à l'utile. */
data class InfosGroupe(
    val id: String,
    val nom: String,
    val membres: List<MembreGroupe>,
    val moiAdmin: Boolean,
    val moiMembre: Boolean,
)

/** Lit un groupe renvoyé par le serveur (forme Groupe de packages/shared) ; les champs absents prennent une valeur neutre. */
fun lireInfosGroupe(g: JsonObject): InfosGroupe {
    val membres = (g["membres"] as? JsonArray).orEmpty().mapNotNull { element ->
        val m = element as? JsonObject ?: return@mapNotNull null
        val id = m.texte("id").ifEmpty { return@mapNotNull null }
        MembreGroupe(id, m.texte("nom"), m.texteOuNul("pseudo"), m.texte("role") == "admin", m.vrai("estSoi"))
    }
    // Un serveur qui n'envoie pas moiMembre : la présence dans la liste fait foi.
    val moiMembre = if ("moiMembre" in g) g.vrai("moiMembre") else membres.any { it.estSoi }
    return InfosGroupe(
        id = g.texte("id"),
        nom = g.texte("nom"),
        membres = membres.sortedWith(compareByDescending<MembreGroupe> { it.estSoi }.thenByDescending { it.admin }.thenBy { it.nom.lowercase() }),
        moiAdmin = g.vrai("moiAdmin"),
        moiMembre = moiMembre,
    )
}

/** Issue d'une action sur un groupe : le groupe à jour, ou le message du serveur, rendu tel quel. */
sealed interface ResultatInfosGroupe {
    data class Ok(val infos: InfosGroupe) : ResultatInfosGroupe

    data class Echec(val message: String) : ResultatInfosGroupe
}
