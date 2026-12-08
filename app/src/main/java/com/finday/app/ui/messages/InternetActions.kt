package com.finday.app.ui.messages

import com.finday.app.AppContainer
import com.finday.app.unichat.AdresseInterne
import com.finday.app.unichat.EtatCompte
import kotlinx.coroutines.flow.first

/**
 * Gestes de la liste (épingler, archiver, lire, supprimer) appliqués aussi à la
 * part Internet. La liste ne connaît que des identifiants de fil : positifs pour
 * un fil SMS (qui peut porter une part Internet fusionnée), négatifs pour une
 * conversation sans fil SMS (compte sans numéro, groupe, correspondant joint
 * seulement par Internet). Ces conversations n'ont pas de ligne dans la base SMS :
 * leur épingle et leur archive vivent dans l'état local de la façade Internet.
 */
internal class CibleInternet(
    /** Adresse interne stable (compte ou groupe) : clé de l'état local. */
    val cle: String,
    val utilisateurId: String?,
    val groupeId: String?,
)

/** Retrouve, pour ces identifiants de fil, la discussion Internet qui s'y rattache. */
internal suspend fun ciblesInternet(c: AppContainer, ids: Collection<Long>): List<CibleInternet> {
    if (ids.isEmpty() || c.internet.etat.value !is EtatCompte.Connecte) return emptyList()
    val sms = c.sms.conversations.value.orEmpty()
    val sansFil = ids.any { it < 0 }
    val comptes = if (sansFil) c.internet.conversations().first() else emptyList()
    val groupes = if (sansFil) c.internet.conversationsGroupes().first() else emptyList()
    val cibles = ArrayList<CibleInternet>()
    for (id in ids) {
        if (id > 0) {
            // Fil SMS fusionné : sa part Internet est celle du compte rattaché à son numéro.
            val conv = sms.firstOrNull { it.threadId == id && !it.isGroup } ?: continue
            val u = c.internet.contactPour(conv.address)?.utilisateurId ?: continue
            cibles += CibleInternet(AdresseInterne.compte(u), u, null)
        } else {
            val compte = comptes.firstOrNull { threadIdCompte(it.utilisateurId) == id }
            val groupe = groupes.firstOrNull { threadIdGroupe(it.id) == id }
            when {
                compte != null -> cibles += CibleInternet(AdresseInterne.compte(compte.utilisateurId), compte.utilisateurId, null)
                groupe != null -> cibles += CibleInternet(AdresseInterne.groupe(groupe.id), null, groupe.id)
            }
        }
    }
    return cibles
}

internal suspend fun epinglerTout(c: AppContainer, ids: Collection<Long>, epingler: Boolean) {
    val sms = ids.filter { it > 0 }
    if (sms.isNotEmpty()) c.sms.setPinned(sms, epingler)
    val cles = ciblesInternet(c, ids.filter { it < 0 }).map { it.cle }
    if (cles.isNotEmpty()) c.internet.epinglerLocalement(cles, epingler)
}

internal suspend fun archiverTout(c: AppContainer, ids: Collection<Long>, archiver: Boolean) {
    val sms = ids.filter { it > 0 }
    if (sms.isNotEmpty()) c.sms.setArchived(sms, archiver)
    val cles = ciblesInternet(c, ids.filter { it < 0 }).map { it.cle }
    if (cles.isNotEmpty()) c.internet.archiverLocalement(cles, archiver)
}

/** Marque lu la part Internet (le fil SMS, lui, relève du rôle SMS et reste à la charge de l'appelant). */
internal suspend fun lireInternet(c: AppContainer, ids: Collection<Long>) {
    ciblesInternet(c, ids).forEach { t ->
        if (t.groupeId != null) c.internet.marquerLuGroupe(t.groupeId) else t.utilisateurId?.let { c.internet.marquerLu(it) }
    }
}

/**
 * Supprime ces fils : la part Internet est vidée sur ce téléphone (sans toucher au
 * correspondant), puis les fils SMS sont effacés. La part Internet est résolue avant,
 * tant que le fil SMS existe encore pour retrouver son numéro.
 */
internal suspend fun supprimerFils(c: AppContainer, ids: Collection<Long>) {
    ciblesInternet(c, ids).forEach { c.internet.supprimerConversation(it.utilisateurId, it.groupeId) }
    val sms = ids.filter { it > 0 }
    if (sms.isNotEmpty()) c.sms.deleteThreads(sms)
}
