package com.finday.app.unichat

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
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
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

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
            // Une exception ici tuerait le processus de réception : le réveil est consigné et rien de plus.
            "message" -> runCatching { messageRecu() }.onFailure { Journal.event("internet_reveil", "echec_" + it.javaClass.simpleName) }
            // Offre d'appel Internet : la synchronisation la livre au gestionnaire d'appels, qui sonne.
            "appel" -> runCatching { appelRecu() }.onFailure { Journal.event("internet_reveil", "echec_appel_" + it.javaClass.simpleName) }
            // Réveil d'essai demandé depuis les réglages : affiché même Finday ouverte, c'est son seul objet.
            "essai" -> runCatching { essaiRecu() }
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

    /**
     * Réveil pour un appel : synchronisation immédiate, comme pour un message. L'offre est lue
     * par le gestionnaire d'appels, qui l'ignore si elle a plus de 45 s et sonne sinon ;
     * la notification plein écran vient de son service de premier plan, pas d'ici.
     */
    private fun appelRecu() {
        val c = applicationContext.app
        // Au premier plan, le temps réel livre déjà l'offre.
        if (c.internet.auPremierPlan) return
        Journal.event("internet_reveil", "appel")
        // Le gestionnaire d'appels est créé avec le conteneur : il est déjà branché quand l'offre arrive.
        runBlocking { withTimeoutOrNull(DELAI_SYNCHRO) { runCatching { c.internet.synchroniser() } } }
    }

    @SuppressLint("MissingPermission")
    private fun essaiRecu() {
        Journal.event("internet_reveil", "essai")
        if (!peutNotifier()) return
        val notification = NotificationCompat.Builder(this, Channels.MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(this, R.color.finday_bleu))
            .setContentTitle(getString(R.string.internet_essai_notif_titre))
            .setContentText(getString(R.string.internet_essai_notif_texte))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(this).notify(ID_ESSAI, notification)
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
            // La notification ouvre la conversation : le groupe, ou le fil du correspondant (SMS fusionné s'il a un numéro).
            val adresse = if (groupe != null) AdresseInterne.groupe(groupe) else adresseDirecte(dernier.utilisateurId)
            val ouvrirIci = PendingIntent.getActivity(
                this,
                identifiant(cle),
                MainActivity.groupIntent(this, adresse),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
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
                .addAction(actionRepondre(cle, dernier.utilisateurId, groupe))
                .addAction(actionLu(cle, dernier.utilisateurId, groupe))
                .build()
            NotificationManagerCompat.from(this).notify(identifiant(cle), notification)
        }
    }

    /** Numéro qui porte la conversation du correspondant, sinon son adresse interne. */
    private fun adresseDirecte(utilisateurId: String): String =
        com.finday.app.appels.NotificationsAppel.adresseConversation(this, utilisateurId)

    private fun actionIntent(action: String, cle: String, utilisateurId: String, groupe: String?, code: Int, mutable: Boolean): PendingIntent {
        val intent = Intent(this, InternetActionReceiver::class.java)
            .setAction(action)
            .putExtra(NotificationsInternet.EXTRA_UTILISATEUR, utilisateurId)
            .putExtra(NotificationsInternet.EXTRA_GROUPE, groupe.orEmpty())
        val drapeau = if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(this, NotificationsInternet.codeRequete(cle, code), intent, PendingIntent.FLAG_UPDATE_CURRENT or drapeau)
    }

    /** Réponse directe : le texte part par Internet, dans la même discussion (groupe compris). */
    private fun actionRepondre(cle: String, utilisateurId: String, groupe: String?): NotificationCompat.Action {
        val saisie = RemoteInput.Builder(NotificationsInternet.KEY_REPONSE)
            .setLabel(getString(R.string.msg_notif_reply_hint))
            .build()
        return NotificationCompat.Action.Builder(
            0,
            getString(R.string.msg_notif_reply),
            actionIntent(NotificationsInternet.ACTION_REPONDRE, cle, utilisateurId, groupe, 1, mutable = true),
        )
            .addRemoteInput(saisie)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .setAllowGeneratedReplies(true)
            .build()
    }

    private fun actionLu(cle: String, utilisateurId: String, groupe: String?): NotificationCompat.Action =
        NotificationCompat.Action.Builder(
            0,
            getString(R.string.msg_mark_read),
            actionIntent(NotificationsInternet.ACTION_LU, cle, utilisateurId, groupe, 2, mutable = false),
        )
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()

    private fun identifiant(discussion: String): Int = NotificationsInternet.identifiant(discussion)

    private companion object {
        const val DELAI_SYNCHRO = 15_000L
        const val DELAI_JETON = 10_000L

        /** Hors des plages de NotificationIds et des notifications par discussion (2 000 000 et plus). */
        const val ID_ESSAI = 1_999_999
    }
}
