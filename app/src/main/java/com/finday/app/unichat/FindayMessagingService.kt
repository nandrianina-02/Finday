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
import com.finday.app.core.theme.CouleurNotification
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
            "message" -> runCatching { messageRecu(message.data) }.onFailure { Journal.event("internet_reveil", "echec_" + it.javaClass.simpleName) }
            // Action marquée pour réveiller (réaction) : rien à annoncer d'avance, la synchronisation dira s'il y a lieu.
            "action" -> runCatching { actionRecue() }.onFailure { Journal.event("internet_reveil", "echec_action_" + it.javaClass.simpleName) }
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

    /**
     * Deux temps, pour que la notification n'attende pas le réseau. D'abord, dès le réveil,
     * « Nouveau message » au nom de l'expéditeur, lu dans la base du téléphone (le serveur
     * joint son identifiant opaque, jamais de nom ni de texte). Ensuite la synchronisation,
     * qui remplace cette annonce par le texte, sans sonner une seconde fois. Avant, rien ne
     * s'affichait avant la vérification des clés, l'ouverture du temps réel et le rattrapage.
     */
    private fun messageRecu(donnees: Map<String, String>) {
        val internet = applicationContext.app.internet
        // Au premier plan, le temps réel reçoit déjà le message : une notification ferait doublon. Le
        // réveil prouve pourtant qu'il y a du neuf : la connexion est sondée, au cas où elle serait morte.
        if (internet.auPremierPlan) {
            internet.sonder()
            return
        }
        Journal.event("internet_reveil", "")
        val conversation = donnees["conversation"].orEmpty()
        val de = donnees["de"].orEmpty()
        val cleAttente = if (conversation.isNotEmpty() && de.isNotEmpty()) cleDiscussion(conversation, de) else null
        var annonce = false
        if (cleAttente != null) {
            val apercu = runBlocking { withTimeoutOrNull(DELAI_APERCU) { runCatching { internet.apercuReveil(conversation, de) }.getOrNull() } }
            if (apercu != null && !apercu.muette) annonce = notifierAttente(cleAttente, apercu, de)
        }
        // onMessageReceived dispose d'une vingtaine de secondes : la synchronisation s'arrête avant.
        val recus = runBlocking { withTimeoutOrNull(DELAI_SYNCHRO) { internet.synchroniser(rapide = true) } }
        val silencieuses = if (annonce && cleAttente != null) setOf(cleAttente) else emptySet()
        if (!recus.isNullOrEmpty()) notifier(recus, silencieuses)
        // Journal rattrapé sans nouveau message de cette discussion (déjà lu ailleurs, modification,
        // sourdine posée entre-temps) : l'annonce provisoire disparaît. Sur un délai dépassé, elle reste.
        val couverte = recus.orEmpty().any { cleDiscussion(it) == cleAttente }
        if (annonce && cleAttente != null && !couverte && recus != null && internet.derniereSynchroComplete) {
            NotificationManagerCompat.from(this).cancel(identifiant(cleAttente))
        }
    }

    /** Réveil pour une action (réaction à l'un de mes messages) : synchronisation, puis notification s'il y a lieu. */
    private fun actionRecue() {
        val internet = applicationContext.app.internet
        // Au premier plan, la réaction s'affiche déjà sur le message.
        if (internet.auPremierPlan) {
            internet.sonder()
            return
        }
        Journal.event("internet_reveil", "action")
        val recus = runBlocking { withTimeoutOrNull(DELAI_SYNCHRO) { internet.synchroniser(rapide = true) } }
        if (!recus.isNullOrEmpty()) notifier(recus)
    }

    /** Clé d'une discussion pour les notifications : le groupe, ou l'expéditeur d'un message direct. */
    private fun cleDiscussion(conversation: String, de: String): String = if (conversation.startsWith("g:")) conversation else "d:$de"

    private fun cleDiscussion(m: MessageRecu): String = m.groupeId?.let { "g:$it" } ?: "d:${m.utilisateurId}"

    /** Version sans contenu, pour l'écran verrouillé. */
    private fun versionPublique(): android.app.Notification = NotificationCompat.Builder(this, Channels.MESSAGES)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(CouleurNotification.argb(this))
        .setContentTitle(getString(R.string.app_name))
        .setContentText(getString(R.string.internet_notif_nouveau_message))
        .build()

    /** Ouvre la discussion : le groupe, ou le fil du correspondant (SMS fusionné s'il a un numéro). */
    private fun ouvrirDiscussion(cle: String, utilisateurId: String, groupe: String?): PendingIntent {
        val adresse = if (groupe != null) AdresseInterne.groupe(groupe) else adresseDirecte(utilisateurId)
        return PendingIntent.getActivity(
            this,
            identifiant(cle),
            MainActivity.groupIntent(this, adresse),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * Annonce immédiate, avant la synchronisation. Rien si une notification de cette discussion
     * est déjà affichée : elle sera mise à jour par la synchronisation, et la remplacer par
     * « Nouveau message » effacerait le texte des messages précédents.
     */
    @SuppressLint("MissingPermission")
    private fun notifierAttente(cle: String, a: ApercuReveil, de: String): Boolean {
        if (!peutNotifier()) return false
        val id = identifiant(cle)
        val affichees = getSystemService(android.app.NotificationManager::class.java)?.activeNotifications.orEmpty()
        if (affichees.any { it.id == id }) return false
        val reglages = runBlocking { applicationContext.app.prefs.current() }
        val generique = getString(R.string.internet_notif_nouveau_message)
        val avecApercu = reglages.notificationPreview
        val titre = when {
            !avecApercu -> getString(R.string.app_name)
            a.groupeId != null -> a.nomGroupe.ifBlank { getString(R.string.internet_groupe_sans_nom) }
            a.nom.isNotEmpty() -> a.nom
            else -> getString(R.string.app_name)
        }
        val texte = if (avecApercu && a.groupeId != null && a.nom.isNotEmpty()) getString(R.string.internet_notif_groupe_ligne, a.nom, generique) else generique
        val notification = NotificationCompat.Builder(this, Channels.MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(CouleurNotification.argb(this))
            .setContentTitle(titre)
            .setContentText(texte)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(if (reglages.showOnLockScreen) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(versionPublique())
            .setContentIntent(ouvrirDiscussion(cle, de, a.groupeId))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(this).notify(id, notification)
        Journal.event("internet_reveil", "annonce")
        return true
    }

    /**
     * Réveil pour un appel : synchronisation immédiate, comme pour un message. L'offre est lue
     * par le gestionnaire d'appels, qui l'ignore si elle a plus de 45 s et sonne sinon ;
     * la notification plein écran vient de son service de premier plan, pas d'ici.
     */
    private fun appelRecu() {
        val c = applicationContext.app
        // Au premier plan, le temps réel livre déjà l'offre ; une connexion morte la perdrait : elle est sondée.
        if (c.internet.auPremierPlan) {
            c.internet.sonder()
            return
        }
        Journal.event("internet_reveil", "appel")
        // Le gestionnaire d'appels est créé avec le conteneur : il est déjà branché quand l'offre arrive.
        // Clés locales sans vérification préalable : la sonnerie n'attend pas les allers-retours au serveur.
        runBlocking { withTimeoutOrNull(DELAI_SYNCHRO) { runCatching { c.internet.synchroniser(rapide = true) } } }
    }

    @SuppressLint("MissingPermission")
    private fun essaiRecu() {
        Journal.event("internet_reveil", "essai")
        if (!peutNotifier()) return
        val notification = NotificationCompat.Builder(this, Channels.MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(CouleurNotification.argb(this))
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
    private fun notifier(recus: List<MessageRecu>, silencieuses: Set<String> = emptySet()) {
        if (!peutNotifier()) return
        val reglages = runBlocking { applicationContext.app.prefs.current() }
        val generique = getString(R.string.internet_notif_nouveau_message)
        val publique = versionPublique()

        // Une notification par discussion : par expéditeur pour un message direct, par groupe pour un message de groupe.
        // Dans un groupe, le titre est le nom du groupe et chaque ligne du texte est précédée du nom de son auteur.
        val parDiscussion = recus.groupBy { cleDiscussion(it) }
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
            val ouvrirIci = ouvrirDiscussion(cle, dernier.utilisateurId, groupe)
            val notification = NotificationCompat.Builder(this, Channels.MESSAGES)
                // Annonce déjà affichée et sonnée au réveil : le texte la remplace sans second son.
                .setOnlyAlertOnce(cle in silencieuses)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(CouleurNotification.argb(this))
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

        /** Lecture locale du nom de l'expéditeur : au-delà, la synchronisation affichera tout d'un coup. */
        const val DELAI_APERCU = 3_000L

        const val ID_ESSAI = com.finday.app.NotificationIds.INTERNET_TEST
    }
}
