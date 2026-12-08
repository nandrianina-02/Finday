package com.finday.app.unichat

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.finday.app.app
import com.finday.app.core.log.Journal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Actions des notifications de messages Internet : répondre sans ouvrir Finday et
 * marquer comme lu, comme pour les SMS (CDC 13). Le travail réseau se fait
 * dans la portée de l'application, le temps que goAsync() laisse au récepteur.
 */
class InternetActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val c = context.app
        val utilisateur = intent.getStringExtra(NotificationsInternet.EXTRA_UTILISATEUR)?.takeIf { it.isNotEmpty() }
        val groupe = intent.getStringExtra(NotificationsInternet.EXTRA_GROUPE)?.takeIf { it.isNotEmpty() }
        if (utilisateur == null && groupe == null) return
        val identifiant = NotificationsInternet.identifiant(NotificationsInternet.cleDiscussion(utilisateur.orEmpty(), groupe))
        when (intent.action) {
            NotificationsInternet.ACTION_REPONDRE -> {
                val texte = NotificationsInternet.texteReponse(
                    RemoteInput.getResultsFromIntent(intent)?.getCharSequence(NotificationsInternet.KEY_REPONSE),
                ) ?: return
                val enCours = goAsync()
                c.scope.launch(Dispatchers.IO) {
                    try {
                        // Le texte n'est jamais journalisé (CDC 17) : seul l'issue l'est.
                        val parti = c.internet.repondreEnArrierePlan(utilisateur, groupe, texte)
                        Journal.event("internet_reponse_notification", if (parti) "envoyee" else "refusee")
                        // Réponse partie : la notification se retire, sans quoi Android l'afficherait en attente.
                        // Refusée (déconnecté, clés absentes), elle reste pour qu'on puisse ouvrir la conversation.
                        if (parti) NotificationManagerCompat.from(context).cancel(identifiant)
                    } catch (e: Exception) {
                        Journal.error("internet_reponse_notification", e)
                    } finally {
                        enCours.finish()
                    }
                }
            }
            NotificationsInternet.ACTION_LU -> {
                val enCours = goAsync()
                c.scope.launch(Dispatchers.IO) {
                    try {
                        c.internet.lireEnArrierePlan(utilisateur, groupe)
                        NotificationManagerCompat.from(context).cancel(identifiant)
                    } catch (e: Exception) {
                        Journal.error("internet_lu_notification", e)
                    } finally {
                        enCours.finish()
                    }
                }
            }
        }
    }
}
