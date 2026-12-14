package com.finday.app.data.restauration

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Ce que répond Google à une demande d'accès au dossier privé de Finday dans Drive. */
sealed interface AccesDrive {
    data class Accorde(val jeton: String) : AccesDrive

    /**
     * La personne doit choisir son compte ou consentir : l'intention s'ouvre
     * depuis l'interface seulement. En arrière-plan, on s'arrête là.
     */
    data class AConfirmer(val intention: PendingIntent) : AccesDrive
}

/** Google n'a pas rendu de jeton (services Google absents, compte retiré, réseau). */
class DriveIndisponible(cause: Throwable? = null) : Exception("drive-indisponible", cause)

/**
 * Accès à Drive par l'AuthorizationClient de Google Identity : la seule portée
 * demandée est drive.appdata, le dossier caché propre à l'application. Finday
 * ne voit ni ne touche aucun autre fichier du Drive, et l'utilisateur ne voit
 * pas ce dossier dans son Drive (il peut seulement le supprimer depuis les
 * réglages de Drive, « Gérer les applications »).
 */
object AutorisationDrive {

    const val PORTEE = "https://www.googleapis.com/auth/drive.appdata"

    private fun requete(): AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(PORTEE))).build()

    /**
     * Demande un jeton. Une fois l'accès accordé, Google le rend sans rien
     * afficher, ce qui permet à la sauvegarde quotidienne de tourner seule.
     */
    suspend fun demander(contexte: Context): AccesDrive {
        val resultat = try {
            Identity.getAuthorizationClient(contexte).authorize(requete()).attendre()
        } catch (e: Exception) {
            throw DriveIndisponible(e)
        }
        val intention = resultat.pendingIntent
        if (resultat.hasResolution() && intention != null) return AccesDrive.AConfirmer(intention)
        val jeton = resultat.accessToken ?: throw DriveIndisponible()
        return AccesDrive.Accorde(jeton)
    }

    /**
     * Retire un jeton refusé par Drive du cache de Google : sans cela, Google
     * rendrait le même jeton périmé à la demande suivante.
     */
    suspend fun oublierJeton(contexte: Context, jeton: String) {
        withContext(Dispatchers.IO) {
            runCatching { com.google.android.gms.auth.GoogleAuthUtil.clearToken(contexte, jeton) }
        }
    }

    /** Le jeton rendu après le consentement affiché par [AccesDrive.AConfirmer], ou null si la personne a refusé. */
    fun lireRetour(contexte: Context, donnees: Intent?): String? =
        runCatching { Identity.getAuthorizationClient(contexte).getAuthorizationResultFromIntent(donnees).accessToken }
            .getOrNull()
}

/** Attente d'une tâche des services Google sans ajouter kotlinx-coroutines-play-services. */
internal suspend fun <T> Task<T>.attendre(): T = suspendCancellableCoroutine { suite ->
    addOnSuccessListener { suite.resume(it) }
    addOnFailureListener { suite.resumeWithException(it) }
    addOnCanceledListener { suite.cancel() }
}
