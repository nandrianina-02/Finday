package com.finday.app.ui.messages

import com.finday.app.AppContainer
import com.finday.app.core.util.Category
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.sms.Box
import com.finday.app.data.sms.Conversation
import com.finday.app.data.sms.Delivery
import com.finday.app.data.sms.Message
import com.finday.app.R
import com.finday.app.unichat.AdresseInterne
import com.finday.app.unichat.ConversationInternet
import com.finday.app.unichat.EtatCompte
import com.finday.app.unichat.EtatMessageInternet
import com.finday.app.unichat.MessageInternet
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
    // Dans un groupe, le nom de l'auteur s'affiche au-dessus des messages reçus ; un nom pas encore connu est remplacé par auteurSiGroupe.
    author = if (auteurSiGroupe != null && !sortant) auteur.ifBlank { auteurSiGroupe } else null,
)

/**
 * Conversations SMS enrichies des échanges Internet : une conversation dont
 * le correspondant a écrit par Internet prend son dernier message, sa date
 * et ses non-lus ; un correspondant joint seulement par Internet apparaît
 * comme une conversation de plus (identifiant négatif, sans fil SMS). Un compte
 * sans numéro connu et un groupe Internet y figurent aussi, à une adresse interne.
 */
internal fun conversationsAvecInternet(c: AppContainer): Flow<List<Conversation>?> =
    combine(c.sms.conversations, c.internet.conversations(), c.internet.conversationsGroupes(), c.internet.contactsInternet, c.internet.etat) { sms, internet, groupes, contacts, etat ->
        if (sms == null) return@combine null
        if (etat !is EtatCompte.Connecte || (internet.isEmpty() && groupes.isEmpty())) return@combine sms
        val numeroDe = contacts.entries.associate { (numero, contact) -> contact.utilisateurId to numero }
        val parCle = internet.mapNotNull { ic -> numeroDe[ic.utilisateurId]?.let { PhoneNumbers.key(it) to (ic to it) } }.toMap()
        val joints = HashSet<String>()
        val fusion = sms.map { conv ->
            val cle = PhoneNumbers.key(conv.address)
            val trouve = if (conv.isGroup) null else parCle[cle]
            if (trouve == null) {
                conv
            } else {
                joints += cle
                val (ic, _) = trouve
                if (ic.date > conv.date) {
                    conv.copy(snippet = ic.dernierTexte, date = ic.date, unread = conv.unread + ic.nonLus)
                } else {
                    conv.copy(unread = conv.unread + ic.nonLus)
                }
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
        val sansNumero = internet.filter { it.utilisateurId !in numeroDe }.map { ic ->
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
                threadId = -(abs(("g:" + g.id).hashCode().toLong()) + 1),
                addresses = listOf(AdresseInterne.groupe(g.id)),
                title = g.nom.ifBlank { c.context.getString(R.string.internet_groupe_sans_nom) },
                contactId = null,
                photoUri = null,
                snippet = g.dernierTexte,
                date = g.date,
                unread = g.nonLus,
                messageCount = 1,
                pinned = false,
                archived = false,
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

/** Conversation sans fil SMS : identifiant négatif dérivé du compte, ouverte par son adresse. */
private fun conversationInternet(
    ic: ConversationInternet,
    adresse: String,
    titre: String,
    contactId: Long?,
    photoUri: String?,
    inconnu: Boolean,
): Conversation = Conversation(
    threadId = -(abs(ic.utilisateurId.hashCode().toLong()) + 1),
    addresses = listOf(adresse),
    title = titre,
    contactId = contactId,
    photoUri = photoUri,
    snippet = ic.dernierTexte,
    date = ic.date,
    unread = ic.nonLus,
    messageCount = 1,
    pinned = false,
    archived = false,
    spam = false,
    category = Category.PERSONAL,
    isUnknown = inconnu,
    hasError = false,
    hasAttachment = false,
    draft = null,
)
