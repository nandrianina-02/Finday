package com.finday.app.ui.messages

import com.finday.app.AppContainer
import com.finday.app.core.util.Category
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.sms.Box
import com.finday.app.data.sms.Conversation
import com.finday.app.data.sms.Delivery
import com.finday.app.data.sms.EtatConversation
import com.finday.app.data.sms.Message
import com.finday.app.R
import com.finday.app.unichat.AdresseInterne
import com.finday.app.unichat.ArchivesLogique
import com.finday.app.unichat.ConversationInternet
import com.finday.app.unichat.EtatMessageInternet
import com.finday.app.unichat.MessageInternet
import com.finday.app.unichat.ResultatRecherche
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlin.math.abs

/*
 * Une seule liste pour l'utilisateur : les messages Internet (Finday et
 * UniChat) rejoignent la conversation SMS du même numéro, avec le même
 * design ; seule une mention discrète sous la bulle indique le canal.
 */

/** Message Internet affiché comme un message de la conversation. */
internal fun MessageInternet.versMessage(threadId: Long, numero: String, auteurSiGroupe: String? = null): Message = Message(
    id = abs(id.hashCode().toLong()),
    threadId = threadId,
    address = numero,
    body = texte,
    date = date,
    box = when {
        !sortant -> Box.RECEIVED
        etat == EtatMessageInternet.ATTENTE -> Box.SENDING
        etat == EtatMessageInternet.ECHEC -> Box.FAILED
        else -> Box.SENT
    },
    delivery = if (sortant && (etat == EtatMessageInternet.REMIS || etat == EtatMessageInternet.LU)) Delivery.DELIVERED else Delivery.NONE,
    read = true,
    subscriptionId = -1,
    viaInternet = true,
    internetId = id,
    seen = sortant && etat == EtatMessageInternet.LU,
    deliveredAt = remisLe,
    readAt = luLe,
    // Dans un groupe, le nom de l'auteur s'affiche au-dessus des messages reçus ; un nom pas encore connu est remplacé par auteurSiGroupe.
    author = if (auteurSiGroupe != null && !sortant) auteur.ifBlank { auteurSiGroupe } else null,
    compteArchive = compteArchive,
)

/**
 * Conversations SMS enrichies des échanges Internet : une conversation dont
 * le correspondant a écrit par Internet prend son dernier message, sa date
 * et ses non-lus ; un correspondant joint seulement par Internet apparaît
 * comme une conversation de plus (identifiant négatif, sans fil SMS). Un compte
 * sans numéro connu et un groupe Internet y figurent aussi, à une adresse interne.
 */
internal fun conversationsAvecInternet(c: AppContainer): Flow<List<Conversation>?> {
    // Les discussions des comptes déconnectés ou anciens restent sur le téléphone : lues dans leur base, en lecture seule,
    // elles se fondent avec celles du compte ouvert (même correspondant, même fil) au lieu de disparaître.
    val discussions = combine(c.internet.conversations(), c.internet.conversationsGroupes(), c.internet.conversationsArchivees()) { directes, groupes, archives ->
        ArchivesLogique.fusionnerDirectes(directes, archives.first) to ArchivesLogique.fusionnerGroupes(groupes, archives.second)
    }
    return combine(c.sms.conversations, discussions, c.internet.contactsInternet) { sms, (internet, groupes), contacts ->
        if (sms == null) return@combine null
        if (internet.isEmpty() && groupes.isEmpty()) return@combine sms
        // Un compte peut avoir deux numéros dans le répertoire (double SIM) : aucun n'est perdu.
        // La conversation Internet se rattache au fil SMS le plus récent parmi ses numéros.
        val numerosDe = contacts.entries.groupBy({ it.value.utilisateurId }, { it.key })
        val dateSms = sms.filter { !it.isGroup }.groupBy { PhoneNumbers.key(it.address) }.mapValues { (_, l) -> l.maxOf { it.date } }
        val parCle = HashMap<String, Pair<ConversationInternet, String>>()
        for (ic in internet) {
            val numeros = numerosDe[ic.utilisateurId] ?: continue
            val numero = numeroRattache(numeros, dateSms)
            parCle[PhoneNumbers.key(numero)] = ic to numero
        }
        val joints = HashSet<String>()
        val fusion = sms.map { conv ->
            val cle = PhoneNumbers.key(conv.address)
            val trouve = if (conv.isGroup) null else parCle[cle]
            if (trouve == null) {
                conv
            } else {
                joints += cle
                val (ic, _) = trouve
                fusionnerInternet(conv, ic)
            }
        }
        val index = c.contacts.index.value
        val seules = parCle.filterKeys { it !in joints }.values.map { (ic, numero) ->
            val contact = index.find(numero)
            conversationInternet(
                ic = ic,
                adresse = numero,
                titre = contact?.name ?: ic.nom.ifBlank { PhoneNumbers.pretty(numero) },
                contactId = contact?.id,
                photoUri = contact?.photoUri,
                inconnu = contact == null,
            )
        }
        // Un compte qui a écrit sans être rattaché à un numéro (ni répertoire, ni conversation SMS) :
        // ses messages seraient invisibles. Il paraît sous son nom UniChat, à une adresse interne non composable.
        val sansNumero = internet.filter { it.utilisateurId !in numerosDe }.map { ic ->
            conversationInternet(
                ic = ic,
                adresse = AdresseInterne.compte(ic.utilisateurId),
                titre = ic.nom.ifBlank { c.context.getString(R.string.internet_compte_sans_nom) },
                contactId = null,
                photoUri = null,
                inconnu = false,
            )
        }
        val enGroupe = groupes.map { g ->
            Conversation(
                threadId = threadIdGroupe(g.id),
                addresses = listOf(AdresseInterne.groupe(g.id)),
                title = g.nom.ifBlank { c.context.getString(R.string.internet_groupe_sans_nom) },
                contactId = null,
                photoUri = null,
                snippet = g.dernierTexte,
                date = g.date,
                unread = g.nonLus,
                messageCount = 1,
                pinned = g.epinglee,
                archived = g.archivee,
                muteUntil = if (g.muette) Long.MAX_VALUE else 0L,
                spam = false,
                category = Category.PERSONAL,
                isUnknown = false,
                hasError = false,
                hasAttachment = false,
                draft = null,
            )
        }
        (fusion + seules + sansNumero + enGroupe).sortedWith(
            compareByDescending<Conversation> { it.pinned }.thenByDescending { it.date },
        )
    }
}

/** Identifiants négatifs : une conversation sans fil SMS n'a pas de thread Android, on en dérive un du compte ou du groupe. */
internal fun threadIdCompte(utilisateurId: String): Long = -(abs(utilisateurId.hashCode().toLong()) + 1)

internal fun threadIdGroupe(groupeId: String): Long = -(abs(("g:" + groupeId).hashCode().toLong()) + 1)

/** Conversation sans fil SMS : identifiant négatif dérivé du compte, ouverte par son adresse. */
private fun conversationInternet(
    ic: ConversationInternet,
    adresse: String,
    titre: String,
    contactId: Long?,
    photoUri: String?,
    inconnu: Boolean,
): Conversation = Conversation(
    threadId = threadIdCompte(ic.utilisateurId),
    addresses = listOf(adresse),
    title = titre,
    contactId = contactId,
    photoUri = photoUri,
    snippet = ic.dernierTexte,
    date = ic.date,
    unread = ic.nonLus,
    messageCount = 1,
    pinned = ic.epinglee,
    archived = ic.archivee,
    muteUntil = if (ic.muette) Long.MAX_VALUE else 0L,
    spam = false,
    category = Category.PERSONAL,
    isUnknown = inconnu,
    hasError = ic.dernierEnEchec,
    hasAttachment = false,
    draft = null,
    lastBox = boiteInternet(ic),
)

/** Sens du dernier message Internet ; l'accusé n'est pas connu à ce niveau, d'où Delivery.NONE. */
private fun boiteInternet(ic: ConversationInternet): Box = when {
    !ic.dernierSortant -> Box.RECEIVED
    ic.dernierEnEchec -> Box.FAILED
    else -> Box.SENT
}

/**
 * Le message le plus récent, SMS ou Internet, donne l'aperçu, la date et l'état d'échec de la
 * conversation : un ancien SMS échoué ne doit pas survivre à un message Internet plus récent.
 */
internal fun fusionnerInternet(conv: Conversation, ic: ConversationInternet): Conversation {
    val nonLus = conv.unread + ic.nonLus
    if (ic.date <= conv.date) return conv.copy(unread = nonLus)
    val (apercu, date, echec) = EtatConversation.dernier(conv.snippet, conv.date, conv.hasError, ic.dernierTexte, ic.date, ic.dernierEnEchec)
    val internet = date == ic.date && ic.date > conv.date
    return conv.copy(
        snippet = apercu, date = date, hasError = echec, hasAttachment = false, unread = nonLus,
        lastBox = if (internet) boiteInternet(ic) else conv.lastBox,
        lastDelivery = if (internet) Delivery.NONE else conv.lastDelivery,
    )
}

/**
 * Adresse sous laquelle l'écran des conversations ouvre une discussion Internet
 * trouvée par la recherche : le numéro qui porte la conversation (même règle que
 * la liste), l'adresse interne d'un compte sans numéro, ou celle du groupe.
 */
internal fun adresseOuverture(c: AppContainer, r: ResultatRecherche): String {
    r.groupeId?.let { return AdresseInterne.groupe(it) }
    val id = r.utilisateurId ?: return ""
    val numeros = c.internet.numerosDe(id)
    if (numeros.isEmpty()) return AdresseInterne.compte(id)
    val dates = c.sms.conversations.value.orEmpty().filter { !it.isGroup }
        .groupBy { PhoneNumbers.key(it.address) }.mapValues { (_, l) -> l.maxOf { it.date } }
    return numeroRattache(numeros, dates)
}

/** Message Internet trouvé, prêt à s'afficher dans les résultats, avec le titre de sa discussion. */
internal class MessageTrouve(val message: Message, val titre: String)

/** Recherche dans les messages Internet du téléphone (CDC 12) : même présentation que les SMS trouvés. */
internal suspend fun rechercherMessagesInternet(c: AppContainer, requete: String, limite: Int): List<MessageTrouve> =
    c.internet.rechercherMessages(requete, limite).map { r ->
        val adresse = adresseOuverture(c, r)
        val contact = if (r.groupeId == null) c.contacts.index.value.find(adresse) else null
        val titre = when {
            r.groupeId != null -> r.nom.ifBlank { c.context.getString(R.string.internet_groupe_sans_nom) }
            contact != null -> contact.name
            r.nom.isNotBlank() -> r.nom
            PhoneNumbers.isDialable(adresse) -> PhoneNumbers.pretty(adresse)
            else -> c.context.getString(R.string.internet_compte_sans_nom)
        }
        MessageTrouve(r.message.versMessage(0L, adresse), titre)
    }
