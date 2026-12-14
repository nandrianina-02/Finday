package com.finday.app.data.restauration

import android.content.Context
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialException

/**
 * Le code de restauration rangé dans le gestionnaire de mots de passe de
 * Google, par Credential Manager. C'est ce qui rend la restauration simple :
 * le gestionnaire suit le compte Google, et sur le nouveau téléphone le code
 * revient tout seul dans le champ. Le contexte doit être celui d'une
 * activité, qui sert d'ancrage aux feuilles du système. Ancien mode
 * seulement : le code à 6 chiffres se retient, et la clé du nouveau mode
 * suit le compte Google par Block Store.
 */
object CodeDansGestionnaire {

    /** Identifiant sous lequel le code apparaît dans le gestionnaire. */
    const val IDENTIFIANT = "Finday – code de restauration"

    enum class Enregistrement { FAIT, ANNULE, INDISPONIBLE }

    suspend fun enregistrer(activite: Context, code: String): Enregistrement = try {
        CredentialManager.create(activite)
            .createCredential(activite, CreatePasswordRequest(IDENTIFIANT, CodeRestauration.afficher(code)))
        Enregistrement.FAIT
    } catch (e: CreateCredentialCancellationException) {
        Enregistrement.ANNULE
    } catch (e: CreateCredentialException) {
        Enregistrement.INDISPONIBLE
    }

    /**
     * Le code retrouvé dans le gestionnaire, ou null (aucun code enregistré,
     * feuille fermée, gestionnaire absent). Un autre mot de passe choisi par
     * erreur est écarté : seul l'identifiant de Finday compte.
     */
    suspend fun retrouver(activite: Context): String? = try {
        val demande = GetCredentialRequest.Builder().addCredentialOption(GetPasswordOption()).build()
        val identifiant = CredentialManager.create(activite).getCredential(activite, demande).credential
        (identifiant as? PasswordCredential)
            ?.takeIf { it.id == IDENTIFIANT }
            ?.let { CodeRestauration.normaliser(it.password) }
    } catch (e: GetCredentialException) {
        null
    }
}
