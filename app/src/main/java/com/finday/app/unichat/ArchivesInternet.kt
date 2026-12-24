package com.finday.app.unichat

import android.content.Context
import com.finday.app.unichat.donnees.Base
import com.finday.app.unichat.donnees.conversationDirecte
import com.finday.app.unichat.donnees.entier
import com.finday.app.unichat.donnees.texte
import com.finday.app.unichat.donnees.texteOuNul
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject

/**
 * Les discussions que l'appareil garde d'un compte qui n'est plus ouvert (déconnexion,
 * autre numéro, autre compte). Se déconnecter ne ferme que la session : la base locale
 * du compte reste, et ses discussions se lisent ici en lecture seule, sans réseau ni clés
 * (les messages y sont déjà en clair). Rien n'y est jamais écrit, sauf ce que l'utilisateur
 * demande lui-même : supprimer un message, une discussion, ou tout effacer.
 *
 * La liste des comptes déjà utilisés vit dans des préférences à part, que la déconnexion
 * ne vide pas ; les bases trouvées sans y figurer (compte d'avant cette version) sont lues aussi.
 */
class ArchivesInternet(private val contexte: Context) {
    private val prefs by lazy { contexte.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val bases = HashMap<String, Base>()

    /** Incrémentée de façon atomique : les archives sont écrites depuis plusieurs fils à la fois. */
    private val _version = MutableStateFlow(0L)

    /** Change quand la liste ou le contenu des archives change (compte retenu, discussion effacée). */
    val version: StateFlow<Long> = _version.asStateFlow()

    fun retenir(compte: CompteConnu) {
        prefs.edit().putString(CLE, ArchivesLogique.encoder(ArchivesLogique.retenir(connus(), compte))).apply()
        _version.update { it + 1 }
    }

    private fun connus(): List<CompteConnu> = ArchivesLogique.decoder(prefs.getString(CLE, null))

    /** Comptes dont les discussions se lisent ici : tous ceux du téléphone, sauf le compte [ouvert]. */
    fun anciens(ouvert: String?): List<CompteConnu> {
        val ids = contexte.databaseList().mapNotNull(ArchivesLogique::idDepuisFichier)
        val anciens = ArchivesLogique.anciens(connus(), ids, ouvert)
        fermerSauf(anciens.map { it.id }.toSet())
        return anciens
    }

    @Synchronized
    private fun base(id: String): Base? {
        bases[id]?.let { return it }
        // Jamais d'ouverture d'une base absente : SQLite en créerait une vide.
        if (!contexte.getDatabasePath("unichat-$id.db").exists()) return null
        return Base(contexte, id).also { bases[id] = it }
    }

    /** Referme les bases lues pour un compte redevenu ouvert (il a désormais sa propre connexion). */
    @Synchronized
    private fun fermerSauf(ids: Set<String>) {
        val aFermer = bases.keys.filter { it !in ids }
        aFermer.forEach { runCatching { bases.remove(it)?.close() } }
    }

    /** Relit les archives (une restauration vient d'y ranger des messages). */
    fun rafraichir() {
        _version.update { it + 1 }
    }

    /** Nom d'une personne tel que le garde la base d'un de ces comptes ; null si aucune ne la connaît. */
    fun nomPersonne(anciens: List<CompteConnu>, id: String): String? =
        anciens.firstNotNullOfOrNull { c -> base(c.id)?.personne(id)?.texteOuNul("nom")?.takeIf { it.isNotBlank() } }

    fun nomGroupe(anciens: List<CompteConnu>, id: String): String? =
        anciens.firstNotNullOfOrNull { c -> base(c.id)?.groupe(id)?.texteOuNul("nom")?.takeIf { it.isNotBlank() } }

    private fun libelle(c: CompteConnu): String = ArchivesLogique.libelle(c)

    /** Discussions à deux et groupes de ces comptes, du plus récent au plus ancien. */
    fun discussions(anciens: List<CompteConnu>): Pair<List<ConversationInternet>, List<ConversationGroupe>> {
        val directes = ArrayList<ConversationInternet>()
        val groupes = ArrayList<ConversationGroupe>()
        for (compte in anciens) {
            val base = base(compte.id) ?: continue
            val liste = runCatching { base.discussions(compte.id) }.getOrDefault(emptyList())
            for (d in liste) {
                if (d.dernier.texte("id").isEmpty()) continue
                val dernier = messageInternetDepuisJson(d.dernier, compte.id)
                val date = d.dernier.entier("le") ?: 0L
                when {
                    d.conversation.startsWith("d:") -> {
                        val parties = d.conversation.split(":")
                        val autre = (if (parties.getOrNull(1) == compte.id) parties.getOrNull(2) else parties.getOrNull(1)) ?: continue
                        directes += ConversationInternet(
                            utilisateurId = autre,
                            nom = base.personne(autre)?.texteOuNul("nom").orEmpty(),
                            dernierTexte = dernier?.texte.orEmpty(),
                            date = date,
                            nonLus = 0,
                            dernierSortant = d.dernier.texte("de") == compte.id,
                        )
                    }
                    d.conversation.startsWith("g:") -> {
                        val id = d.conversation.removePrefix("g:")
                        val apercu = when {
                            dernier == null -> ""
                            dernier.sortant || dernier.texte.isEmpty() -> dernier.texte
                            else -> {
                                val prenom = base.personne(dernier.de)?.texteOuNul("nom")?.substringBefore(' ')
                                if (prenom.isNullOrEmpty()) dernier.texte else "$prenom : ${dernier.texte}"
                            }
                        }
                        groupes += ConversationGroupe(
                            id = id,
                            nom = base.groupe(id)?.texteOuNul("nom").orEmpty(),
                            dernierTexte = apercu,
                            date = date,
                            nonLus = 0,
                        )
                    }
                }
            }
        }
        return directes to groupes
    }

    /** Messages échangés avec [utilisateurId] depuis ces comptes, du plus récent au plus ancien. */
    fun messagesDirects(anciens: List<CompteConnu>, utilisateurId: String): List<MessageInternet> =
        anciens.flatMap { compte ->
            val base = base(compte.id) ?: return@flatMap emptyList()
            lire(base, compte, conversationDirecte(compte.id, utilisateurId), groupe = false)
        }.sortedByDescending { it.date }

    fun messagesGroupe(anciens: List<CompteConnu>, groupeId: String): List<MessageInternet> =
        anciens.flatMap { compte ->
            val base = base(compte.id) ?: return@flatMap emptyList()
            lire(base, compte, "g:$groupeId", groupe = true)
        }.sortedByDescending { it.date }

    private fun lire(base: Base, compte: CompteConnu, conversation: String, groupe: Boolean): List<MessageInternet> =
        runCatching { base.messages(conversation) }.getOrDefault(emptyList()).mapNotNull { m ->
            val message = messageInternetDepuisJson(m, compte.id) ?: return@mapNotNull null
            // Un message resté en attente ne partira jamais : ce compte n'est plus ouvert. On le dit tel quel.
            val etat = if (message.etat == EtatMessageInternet.ATTENTE) EtatMessageInternet.ECHEC else message.etat
            val auteur = if (groupe && !message.sortant) base.personne(message.de)?.texteOuNul("nom").orEmpty() else ""
            message.copy(etat = etat, auteur = auteur, compteArchive = libelle(compte))
        }

    /** Recherche dans les messages de ces comptes (même résultat que la recherche du compte ouvert). */
    fun rechercher(anciens: List<CompteConnu>, requete: String, limite: Int): List<ResultatRecherche> =
        anciens.flatMap { compte ->
            val base = base(compte.id) ?: return@flatMap emptyList()
            runCatching { base.rechercher(requete, limite) }.getOrDefault(emptyList()).mapNotNull { m ->
                trouve(base, compte, m)
            }
        }.sortedByDescending { it.message.date }.take(limite)

    private fun trouve(base: Base, compte: CompteConnu, m: JsonObject): ResultatRecherche? {
        val message = messageInternetDepuisJson(m, compte.id)?.copy(compteArchive = libelle(compte)) ?: return null
        val conversation = m.texte("conversation")
        return when {
            conversation.startsWith("g:") -> {
                val id = conversation.removePrefix("g:")
                val nom = if (message.sortant) "" else base.personne(message.de)?.texteOuNul("nom").orEmpty()
                ResultatRecherche(message.copy(auteur = nom), null, id, base.groupe(id)?.texteOuNul("nom").orEmpty())
            }
            conversation.startsWith("d:") -> {
                val parties = conversation.split(":")
                val autre = (if (parties.getOrNull(1) == compte.id) parties.getOrNull(2) else parties.getOrNull(1)) ?: return null
                ResultatRecherche(message, autre, null, base.personne(autre)?.texteOuNul("nom").orEmpty())
            }
            else -> null
        }
    }

    /** Messages de ces comptes pour la sauvegarde : une entrée par compte qui en a. */
    fun pourSauvegarde(anciens: List<CompteConnu>): List<Pair<String, List<JsonObject>>> =
        anciens.mapNotNull { compte ->
            val base = base(compte.id) ?: return@mapNotNull null
            val messages = runCatching { base.messagesASauvegarder() }.getOrDefault(emptyList())
            if (messages.isEmpty()) null else compte.id to messages
        }

    fun supprimerMessage(anciens: List<CompteConnu>, messageId: String) {
        for (compte in anciens) {
            val base = base(compte.id) ?: continue
            if (base.message(messageId) != null) {
                base.supprimerMessage(messageId)
                base.signaler()
            }
        }
        _version.update { it + 1 }
    }

    fun supprimerConversation(anciens: List<CompteConnu>, utilisateurId: String?, groupeId: String?) {
        for (compte in anciens) {
            val base = base(compte.id) ?: continue
            val conversation = groupeId?.let { "g:$it" } ?: utilisateurId?.let { conversationDirecte(compte.id, it) } ?: continue
            base.supprimerConversationLocale(conversation)
        }
        _version.update { it + 1 }
    }

    /** Efface la base d'un compte de ce téléphone (« Effacer » des discussions d'anciens comptes, suppression du compte). */
    @Synchronized
    fun effacer(id: String) {
        runCatching { bases.remove(id)?.close() }
        contexte.deleteDatabase("unichat-$id.db")
        prefs.edit().putString(CLE, ArchivesLogique.encoder(ArchivesLogique.oublier(connus(), id))).apply()
        _version.update { it + 1 }
    }

    private companion object {
        const val PREFS = "unichat_comptes_connus"
        const val CLE = "comptes"
    }
}
