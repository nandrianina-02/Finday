package com.finday.app.data.restauration

import android.content.Context
import com.finday.app.app
import com.finday.app.unichat.donnees.DepotCoffre
import com.finday.app.unichat.donnees.ErreurServeur
import com.finday.app.unichat.donnees.OuvertureCoffre

/** Ce que répond le serveur à un code saisi pour ouvrir le coffre. */
sealed interface IssueOuverture {
    class Ouvert(val cle: ByteArray) : IssueOuverture

    data class MauvaisCode(val essaisRestants: Int) : IssueOuverture

    /** Dix mauvais codes : la clé a été effacée par le serveur, définitivement. */
    data object Detruit : IssueOuverture

    /** Aucune clé pour ce compte (autre compte Internet que celui de la sauvegarde, ou coffre supprimé). */
    data object Absent : IssueOuverture

    /** Réseau, serveur indisponible, trop d'essais rapprochés : [erreur] porte le message à montrer. */
    data class Echec(val erreur: Throwable) : IssueOuverture
}

/** Le compte Internet n'est pas connecté : sans lui, pas de coffre, donc pas de sauvegarde en ligne. */
class SansCompteInternet : Exception("sans-compte-internet")

/**
 * Le coffre de restauration sur le serveur UniChat (docs/FINDAY.md §14) :
 * il garde la clé de la sauvegarde, chiffrée par son propre secret, et ne la
 * rend qu'au bon code à 6 chiffres, dix essais au plus. Les appels passent
 * par la session du compte Internet ; le code ne figure dans aucun journal.
 */
object CoffreServeur {

    private fun internet(contexte: Context) = contexte.app.internet

    /** Range [cle] derrière [code] ; remplace la clé existante (changement de code, nouvelle activation). */
    suspend fun deposer(contexte: Context, cle: ByteArray, code: String): Result<Unit> {
        val internet = internet(contexte)
        if (!internet.connecte()) return Result.failure(SansCompteInternet())
        return internet.api { findayDeposerCoffre(DepotCoffre(CleSauvegarde.versTexte(cle), code)) }.map { }
    }

    suspend fun ouvrir(contexte: Context, code: String): IssueOuverture {
        val internet = internet(contexte)
        if (!internet.connecte()) return IssueOuverture.Echec(SansCompteInternet())
        return internet.api { findayOuvrirCoffre(OuvertureCoffre(code)) }.fold(
            onSuccess = { r -> CleSauvegarde.depuisTexte(r.cle)?.let { IssueOuverture.Ouvert(it) } ?: IssueOuverture.Echec(IllegalStateException("cle-invalide")) },
            onFailure = ::issueDepuisErreur,
        )
    }

    suspend fun supprimer(contexte: Context): Result<Unit> {
        val internet = internet(contexte)
        if (!internet.connecte()) return Result.failure(SansCompteInternet())
        return internet.api { findaySupprimerCoffre() }
    }

    /** Le refus du serveur ramené à une issue ; 403 sans code « code_incorrect » (session, Origin) reste un échec. */
    fun issueDepuisErreur(e: Throwable): IssueOuverture = when {
        e is ErreurServeur && e.statut == 403 && e.code == "code_incorrect" ->
            if ((e.essaisRestants ?: 0) <= 0) IssueOuverture.Detruit else IssueOuverture.MauvaisCode(e.essaisRestants ?: 0)
        e is ErreurServeur && e.statut == 410 -> IssueOuverture.Detruit
        e is ErreurServeur && e.statut == 404 && e.code == "introuvable" -> IssueOuverture.Absent
        else -> IssueOuverture.Echec(e)
    }
}
