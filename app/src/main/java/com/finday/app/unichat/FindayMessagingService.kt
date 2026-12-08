package com.finday.app.unichat

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.finday.app.Channels
import com.finday.app.MainActivity
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * Réveil par Firebase. Le serveur n'envoie jamais le texte d'un message : le
 * message de données ne porte que son type et la conversation, car il
 * transite par Google. Le texte est récupéré par la connexion chiffrée de
 * l'application, puis déchiffré ici, sur l'appareil.
 */
class FindayMessagingService : FirebaseMessagingService() {

    /** Jeton renouvelé : le serveur doit connaître le nouveau, sans quoi les réveils cessent. */
    override fun onNewToken(token: String) {
        val internet = applicationContext.app.internet
        if (!internet.connecte() || !internet.notificationsActivees()) return
        // Le service a peu de temps : l'envoi tient dans cette fenêtre, sinon le jeton sera redonné au prochain démarrage.
        runBlocking { withTimeoutOrNull(DELAI_JETON) { runCatching { internet.envoyerJeton(token) } } }
        Journal.event("internet_jeton", "renouvele")
    }

    override fun onMessageReceived(message: RemoteMessage) {
        when (message.data["type"]) {
            "message" -> messageRecu()
            // Annonce de l'équipe : l'agent la lit sur le serveur (le message poussé ne contient aucun texte).
            "finday_annonce" -> runBlocking { withTimeoutOrNull(DELAI_SYNCHRO) { runCatching { applicationContext.app.agent.actualiser() } } }
            // Commande du web (SMS à envoyer) : lue, déchiffrée et exécutée ici, sur l'appareil.
            "finday_commande" -> runBlocking { withTimeoutOrNull(DELAI_SYNCHRO) { runCatching { applicationContext.app.commandes.executer() } } }
        }
    }

    private fun messageRecu() {
        val internet = applicationContext.app.internet
        // Au premier plan, le temps réel reçoit déjà le message : une notification ferait doublon.
        if (internet.auPremierPlan) return
        Journal.event("internet_reveil", "")
        // onMessageReceived dispose d'une vingtaine de secondes : la synchronisation s'arrête avant.
        val recus = runBlocking { withTimeoutOrNull(DELAI_SYNCHRO) { internet.synchroniser() } }.orEmpty()
        if (recus.isNotEmpty()) notifier(recus)
    }

    private fun peutNotifier(): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(this).areNotificationsEnabled()

    /**
     * Une notification par expéditeur ou par groupe, sur le canal des messages. Le nom et le
     * texte n'y figurent que si les réglages de Finday l'autorisent (CDC 17) ;
     * sur l'écran verrouillé, la version publique reste sans contenu.
     */
    @SuppressLint("MissingPermission")
    private fun notifier(recus: List<MessageRecu>) {
        if (!peutNotifier()) return
        val reglages = runBlocking { applicationContext.app.prefs.current() }
        val generique = getString(R.string.internet_notif_nouveau_message)
        val ouvrir = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val publique = NotificationCompat.Builder(this, Channels.MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(this, R.color.finday_bleu))
            .setContentTitle(getString(R.string.app_name))
            .setContentText(generique)
            .build()

        // Une notification par discussion : par expéditeur pour un message direct, par groupe pour un message de groupe.
        // Dans un groupe, le titre est le nom du groupe et chaque ligne du texte est précédée du nom de son auteur.
        val parDiscussion = recus.groupBy { it.groupeId?.let { g -> "g:$g" } ?: "d:${it.utilisateurId}" }
        for ((cle, messages) in parDiscussion) {
            val dernier = messages.maxByOrNull { it.date } ?: continue
            val groupe = dernier.groupeId
            val avecApercu = reglages.notificationPreview
            val sansNom = getString(R.string.app_name)
            val titre = when {
                !avecApercu -> sansNom
                groupe != null -> dernier.nomGroupe.ifBlank { getString(R.string.internet_groupe_sans_nom) }
                dernier.nom.isNotEmpty() -> dernier.nom
                else -> sansNom
            }
            val recents = messages.sortedBy { it.date }.takeLast(6)
            val ligne = { m: MessageRecu ->
                if (groupe != null) {
                    getString(R.string.internet_notif_groupe_ligne, m.nom.ifBlank { getString(R.string.internet_auteur_inconnu) }, m.texte)
                } else {
                    m.texte
                }
            }
            val texte = if (avecApercu) ligne(dernier) else generique
            val ouvrirIci = if (groupe != null) {
                PendingIntent.getActivity(
                    this,
                    identifiant(cle),
                    MainActivity.groupIntent(this, AdresseInterne.groupe(groupe)),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            } else {
                ouvrir
            }
            val notification = NotificationCompat.Builder(this, Channels.MESSAGES)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(ContextCompat.getColor(this, R.color.finday_bleu))
                .setContentTitle(titre)
                .setContentText(texte)
                .setStyle(
                    NotificationCompat.BigTextStyle().bigText(
                        if (avecApercu) recents.joinToString("\n", transform = ligne) else generique,
                    ),
                )
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(if (reglages.showOnLockScreen) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publique)
                .setContentIntent(ouvrirIci)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(this).notify(identifiant(cle), notification)
        }
    }

    /** Stable par discussion (les suivants remplacent la précédente), hors des plages d'identifiants de NotificationIds. */
    private fun identifiant(discussion: String): Int = 2_000_000 + abs(discussion.hashCode() % 1_000_000)

    private companion object {
        const val DELAI_SYNCHRO = 15_000L
        const val DELAI_JETON = 10_000L
    }
}
