package com.finday.app.unichat

import com.finday.app.unichat.donnees.JsonUniChat
import com.finday.app.unichat.donnees.normaliserTelephone
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * Un contact du répertoire auquel un compte Internet est rattaché. Gardé sur
 * ce téléphone seulement : le serveur n'en sait rien, et le contact lui-même
 * n'est pas modifié (CDC 17 : fonctionnement local).
 *
 * [numeros] est la liste des numéros du contact au moment de l'association,
 * déjà normalisés : la fusion des discussions raisonne par numéro.
 */
@Serializable
data class AssociationContact(val contactId: Long, val nom: String, val numeros: List<String>)

/**
 * Logique pure des associations compte Internet vers contact. Un compte sans
 * numéro n'apparaît que sous son nom ; une fois associé, ses messages
 * rejoignent le fil SMS du contact et la discussion porte son nom.
 */
object Associations {
    private val SERIALISEUR = MapSerializer(String.serializer(), AssociationContact.serializer())

    fun lire(brut: String?): Map<String, AssociationContact> {
        if (brut.isNullOrBlank()) return emptyMap()
        return runCatching { JsonUniChat.decodeFromString(SERIALISEUR, brut) }.getOrDefault(emptyMap())
    }

    fun ecrire(associations: Map<String, AssociationContact>): String = JsonUniChat.encodeToString(SERIALISEUR, associations)

    /** Les numéros que la messagerie sait relier à un compte (mobiles malgaches), sans doublon. */
    fun numerosUtilisables(numeros: Collection<String>): List<String> = numeros.mapNotNull(::normaliserTelephone).distinct()

    /**
     * Associe [compteId] au contact. Un contact ne porte qu'un compte et un
     * compte qu'un contact : l'ancienne association de l'un ou de l'autre est remplacée.
     * Sans numéro utilisable, rien ne peut être relié et l'état reste inchangé.
     */
    fun associer(
        actuelles: Map<String, AssociationContact>,
        compteId: String,
        contactId: Long,
        nom: String,
        numeros: Collection<String>,
    ): Map<String, AssociationContact> {
        val utilisables = numerosUtilisables(numeros)
        if (utilisables.isEmpty()) return actuelles
        val sans = actuelles.filter { (id, a) -> id != compteId && a.contactId != contactId }
        return sans + (compteId to AssociationContact(contactId, nom, utilisables))
    }

    fun dissocier(actuelles: Map<String, AssociationContact>, compteId: String): Map<String, AssociationContact> =
        if (compteId in actuelles) actuelles - compteId else actuelles

    /**
     * Ajoute aux comptes découverts (par numéro) ceux que l'utilisateur a
     * associés à la main. Une découverte l'emporte sur une association pour un
     * même numéro : le serveur est la source de vérité de qui possède un numéro.
     * [identite] donne le nom et le nom d'utilisateur connus d'un compte, s'il y en a.
     */
    fun injecter(
        decouverts: Map<String, ContactInternet>,
        associations: Map<String, AssociationContact>,
        identite: (String) -> Pair<String?, String?>,
    ): Map<String, ContactInternet> {
        if (associations.isEmpty()) return decouverts
        val resultat = HashMap(decouverts)
        for ((compteId, a) in associations) {
            val (nom, pseudo) = identite(compteId)
            for (numero in a.numeros) {
                if (numero !in decouverts) resultat[numero] = ContactInternet(compteId, nom ?: a.nom, pseudo, numero)
            }
        }
        return resultat
    }
}
