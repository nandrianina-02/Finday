package com.finday.app.unichat.donnees

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.finday.app.BuildConfig
import com.finday.app.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/** La connexion a été fermée par la personne : rien à afficher. */
class ConnexionAnnulee : Exception()

/** Google n'a pas pu fournir d'identité ; le message est déjà en langue de l'interface. */
class ErreurGoogle(message: String) : Exception(message)

/**
 * Le compte Google choisi dans la feuille du système (Credential Manager).
 * Le jeton rendu porte le nonce délivré par le serveur, et son audience est
 * l'identifiant client web du serveur : c'est lui qui le vérifie. Le contexte
 * doit être celui d'une activité, qui sert d'ancrage à la feuille.
 */
suspend fun jetonGoogle(contexte: Context, nonce: String): String {
    val option = GetGoogleIdOption.Builder()
        .setServerClientId(BuildConfig.GOOGLE_CLIENT_WEB)
        .setNonce(nonce)
        .setFilterByAuthorizedAccounts(false)
        .setAutoSelectEnabled(false)
        .build()
    val demande = GetCredentialRequest.Builder().addCredentialOption(option).build()
    val resultat = try {
        CredentialManager.create(contexte).getCredential(contexte, demande)
    } catch (e: GetCredentialCancellationException) {
        throw ConnexionAnnulee()
    } catch (e: NoCredentialException) {
        throw ErreurGoogle(contexte.getString(R.string.internet_google_aucun_compte))
    } catch (e: GetCredentialException) {
        throw ErreurGoogle(contexte.getString(R.string.internet_google_indisponible))
    }
    val identifiant = resultat.credential
    if (identifiant is CustomCredential && identifiant.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        return GoogleIdTokenCredential.createFrom(identifiant.data).idToken
    }
    throw ErreurGoogle(contexte.getString(R.string.internet_google_sans_identite))
}
