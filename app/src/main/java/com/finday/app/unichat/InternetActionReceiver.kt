package com.finday.app.unichat

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.finday.app.Channels
import com.finday.app.MainActivity
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.core.theme.CouleurNotification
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
                        if (parti) {
                            NotificationManagerCompat.from(context).cancel(identifiant)
                        } else {
                            signalerEchec(context, identifiant, utilisateur, groupe)
                        }
                    } catch (e: Exception) {
                        Journal.error("internet_reponse_notification", e)
                        signalerEchec(context, identifiant, utilisateur, groupe)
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

    /**
     * Réponse refusée (déconnecté, clés absentes) ou en erreur : tant que la notification
     * n'est pas republiée, Android garde l'indicateur d'envoi sous la saisie et l'utilisateur
     * croit le message parti. On la remplace par un échec explicite, sans le texte saisi
     * (CDC 17), qui ouvre la conversation pour réessayer (CDC 22 : signalé, jamais simulé).
     */
    @SuppressLint("MissingPermission")
    private fun signalerEchec(context: Context, identifiant: Int, utilisateur: String?, groupe: String?) {
        val autorise = (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        if (!autorise) {
            // Sans droit de publier, au moins retirer la notification : l'indicateur ne tourne plus.
            runCatching { NotificationManagerCompat.from(context).cancel(identifiant) }
            return
        }
        runCatching {
            val adresse = if (groupe != null) {
                AdresseInterne.groupe(groupe)
            } else {
                com.finday.app.appels.NotificationsAppel.adresseConversation(context, utilisateur.orEmpty())
            }
            val ouvrir = PendingIntent.getActivity(
                context,
                identifiant,
                MainActivity.groupIntent(context, adresse),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, Channels.MESSAGES)
                // Même identifiant que la notification d'origine : elle est remplacée sans nouveau son.
                .setOnlyAlertOnce(true)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(CouleurNotification.argb(context))
                .setContentTitle(context.getString(R.string.internet_reponse_echec_titre))
                .setContentText(context.getString(R.string.internet_reponse_echec_texte))
                .setCategory(NotificationCompat.CATEGORY_ERROR)
                .setContentIntent(ouvrir)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(identifiant, notification)
        }.onFailure { e ->
            Journal.error("internet_reponse_echec", e)
            runCatching { NotificationManagerCompat.from(context).cancel(identifiant) }
        }
    }
}
