package com.finday.app.ui.messages

import com.finday.app.AppContainer
import com.finday.app.core.util.Category
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.sms.Box
import com.finday.app.data.sms.Conversation
import com.finday.app.data.sms.Delivery
import com.finday.app.data.sms.Message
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
internal fun MessageInternet.versMessage(threadId: Long, numero: String): Message = Message(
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
)

/**
 * Conversations SMS enrichies des échanges Internet : une conversation dont
 * le correspondant a écrit par Internet prend son dernier message, sa date
 * et ses non-lus ; un correspondant joint seulement par Internet apparaît
 * comme une conversation de plus (identifiant négatif, sans fil SMS).
 */
internal fun conversationsAvecInternet(c: AppContainer): Flow<List<Conversation>?> =
    combine(c.sms.conversations, c.internet.conversations(), c.internet.contactsInternet, c.internet.etat) { sms, internet, contacts, etat ->
        if (sms == null) return@combine null
        if (etat !is EtatCompte.Connecte || internet.isEmpty()) return@combine sms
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
            Conversation(
                threadId = -(abs(ic.utilisateurId.hashCode().toLong()) + 1),
                addresses = listOf(numero),
                title = contact?.name ?: ic.nom.ifBlank { PhoneNumbers.pretty(numero) },
                contactId = contact?.id,
                photoUri = contact?.photoUri,
                snippet = ic.dernierTexte,
                date = ic.date,
                unread = ic.nonLus,
                messageCount = 1,
                pinned = false,
                archived = false,
                spam = false,
                category = Category.PERSONAL,
                isUnknown = contact == null,
                hasError = false,
                hasAttachment = false,
                draft = null,
            )
        }
        (fusion + seules).sortedWith(
            compareByDescending<Conversation> { it.pinned }.thenByDescending { it.date },
        )
    }
