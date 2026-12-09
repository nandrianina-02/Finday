package com.finday.app.unichat

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Un compte de messagerie Internet déjà utilisé sur ce téléphone. Sa base locale
 * (unichat-<id>.db) survit à la déconnexion : les discussions restent lisibles.
 */
@Serializable
data class CompteConnu(val id: String, val nom: String = "", val numero: String = "")

/** Ce que la zone d'écriture d'une discussion Internet propose. */
enum class ModeEcritureInternet {
    /** Rien ne change. */
    LIBRE,

    /** Un avis au-dessus de la saisie : les SMS restent possibles, pas l'envoi par Internet. */
    AVIS,

    /** Discussion Internet seule, sans compte pour y écrire : la saisie est remplacée par l'avis. */
    LECTURE_SEULE,
}

/**
 * Discussions gardées sur le téléphone : la partie pure, sans Android, qui se teste telle quelle.
 * Les discussions d'un compte déconnecté (ou d'un ancien compte) se lisent dans sa base locale,
 * en lecture seule, et se fondent avec celles du compte ouvert.
 */
object ArchivesLogique {
    private const val PREFIXE_BASE = "unichat-"
    private const val SUFFIXE_BASE = ".db"
    private val json = Json { ignoreUnknownKeys = true }

    /** Identifiant du compte d'après le nom d'un fichier de base ; null pour tout autre fichier (journal compris). */
    fun idDepuisFichier(fichier: String): String? {
        if (!fichier.startsWith(PREFIXE_BASE) || !fichier.endsWith(SUFFIXE_BASE)) return null
        return fichier.removePrefix(PREFIXE_BASE).removeSuffix(SUFFIXE_BASE).takeIf { it.isNotEmpty() }
    }

    fun decoder(texte: String?): List<CompteConnu> {
        if (texte.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(ListSerializer(CompteConnu.serializer()), texte) }
            .getOrDefault(emptyList())
            .filter { it.id.isNotBlank() }
    }

    fun encoder(comptes: List<CompteConnu>): String = json.encodeToString(ListSerializer(CompteConnu.serializer()), comptes)

    /** Ajoute ou met à jour un compte, le plus récent en tête ; un nom ou un numéro vide n'efface pas ce qu'on savait. */
    fun retenir(liste: List<CompteConnu>, compte: CompteConnu): List<CompteConnu> {
        if (compte.id.isBlank()) return liste
        val ancien = liste.firstOrNull { it.id == compte.id }
        val fusionne = CompteConnu(
            id = compte.id,
            nom = compte.nom.ifBlank { ancien?.nom.orEmpty() },
            numero = compte.numero.ifBlank { ancien?.numero.orEmpty() },
        )
        return listOf(fusionne) + liste.filter { it.id != compte.id }
    }

    fun oublier(liste: List<CompteConnu>, id: String): List<CompteConnu> = liste.filter { it.id != id }

    /**
     * Comptes dont les discussions se lisent en lecture seule : ceux dont la base existe sur le
     * téléphone (listés ou simplement trouvés, comme un compte d'avant cette version), sauf le compte
     * ouvert, dont les discussions sont déjà lues en direct.
     */
    fun anciens(connus: List<CompteConnu>, idsDesBases: Collection<String>, ouvert: String?): List<CompteConnu> {
        val presents = idsDesBases.toSet()
        val listes = connus.filter { it.id in presents }
        val trouvesSeulement = (presents - connus.map { it.id }.toSet()).sorted().map { CompteConnu(it) }
        return (listes + trouvesSeulement).filter { it.id != ouvert }
    }

    /**
     * Fond les discussions à deux des anciens comptes dans celles du compte ouvert : un
     * correspondant n'apparaît qu'une fois. Le compte ouvert garde ses réglages et ses non-lus ;
     * l'aperçu et la date viennent du message le plus récent. Un correspondant joint seulement par
     * un ancien compte ressort sans non-lu, sans épingle, archive ni sourdine : rien ne s'y modifie.
     */
    fun fusionnerDirectes(vivantes: List<ConversationInternet>, archivees: List<ConversationInternet>): List<ConversationInternet> {
        if (archivees.isEmpty()) return vivantes
        val parId = LinkedHashMap<String, ConversationInternet>()
        vivantes.forEach { parId[it.utilisateurId] = it }
        for (a in archivees.sortedByDescending { it.date }) {
            val v = parId[a.utilisateurId]
            parId[a.utilisateurId] = when {
                v == null -> a.figee()
                a.date > v.date -> v.copy(
                    nom = v.nom.ifBlank { a.nom },
                    dernierTexte = a.dernierTexte,
                    date = a.date,
                    dernierSortant = a.dernierSortant,
                    dernierEnEchec = false,
                )
                else -> v.copy(nom = v.nom.ifBlank { a.nom })
            }
        }
        return parId.values.toList()
    }

    /** Groupes des anciens comptes ajoutés à ceux du compte ouvert ; un groupe déjà connu en direct garde sa version vivante. */
    fun fusionnerGroupes(vivants: List<ConversationGroupe>, archives: List<ConversationGroupe>): List<ConversationGroupe> {
        if (archives.isEmpty()) return vivants
        val connus = vivants.map { it.id }.toSet()
        val seen = HashSet<String>()
        val ajoutes = archives.sortedByDescending { it.date }
            .filter { it.id !in connus && seen.add(it.id) }
            .map { it.copy(nonLus = 0, epinglee = false, archivee = false, muette = false) }
        return vivants + ajoutes
    }

    private fun ConversationInternet.figee() = copy(nonLus = 0, epinglee = false, archivee = false, muette = false, dernierEnEchec = false)

    /**
     * Zone d'écriture d'une discussion Internet. Un groupe d'un ancien compte et un correspondant
     * sans numéro dont plus aucun compte n'est connecté se lisent sans pouvoir y écrire ; pour un
     * correspondant à numéro, les SMS restent possibles et seul l'envoi par Internet manque.
     */
    fun modeEcriture(
        groupe: Boolean,
        sansNumero: Boolean,
        compteConnecte: Boolean,
        groupeVivant: Boolean,
        aDesArchives: Boolean,
    ): ModeEcritureInternet {
        if (!aDesArchives) return ModeEcritureInternet.LIBRE
        return when {
            groupe -> if (groupeVivant) ModeEcritureInternet.LIBRE else ModeEcritureInternet.LECTURE_SEULE
            sansNumero -> if (compteConnecte) ModeEcritureInternet.LIBRE else ModeEcritureInternet.LECTURE_SEULE
            else -> if (compteConnecte) ModeEcritureInternet.LIBRE else ModeEcritureInternet.AVIS
        }
    }

    /** Libellé d'un compte pour les détails d'un message : son nom, à défaut son numéro ; vide si rien n'est connu. */
    fun libelle(compte: CompteConnu): String = compte.nom.ifBlank { compte.numero }
}
