package com.finday.app.sync

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.UserManager
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.finday.app.MainActivity
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.core.system.Perms
import com.finday.app.core.system.Roles
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.block.BlockRepository
import com.finday.app.data.calls.CallLogRepository
import com.finday.app.data.schedule.ScheduledRepository
import com.finday.app.data.sim.SimRepository
import com.finday.app.data.sms.Conversation
import com.finday.app.data.sms.SendResult
import com.finday.app.data.sms.SmsRepository
import com.finday.app.data.sms.SmsSender
import com.finday.app.unichat.Internet
import com.finday.app.unichat.chiffrement.depuisBase64
import com.finday.app.unichat.chiffrement.octetsVersTexte
import com.finday.app.unichat.chiffrement.ouvrir
import com.finday.app.unichat.chiffrement.texteVersOctets
import com.finday.app.unichat.donnees.CommandeFinday
import com.finday.app.unichat.donnees.ErreurServeur
import com.finday.app.unichat.donnees.JsonUniChat
import com.finday.app.unichat.donnees.ResultatCommande
import com.finday.app.unichat.donnees.entier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Commandes envoyées par UniChat web au téléphone (FINDAY.md sections 4 et 15) :
 * envoyer un SMS, poser un état sur une conversation (lue, épinglée, archivée,
 * en sourdine, indésirable, bloquée), supprimer une conversation, des messages
 * ou des appels, composer un numéro, programmer un SMS ou agir sur un envoi
 * programmé (section 16). Le contenu arrive chiffré par la clé de
 * synchronisation ; le serveur ne sait pas ce qu'il transporte.
 *
 * Une commande ne s'exécute qu'une fois, même si le serveur ne reçoit pas le
 * résultat : l'identifiant de chaque commande est consigné avant l'action,
 * et une commande déjà vue n'est plus jamais rejouée.
 */
class CommandesWeb(
    private val context: Context,
    private val internet: Internet,
    private val service: ServiceFinday,
    private val moteur: MoteurSync,
    private val smsSender: SmsSender,
    private val sims: SimRepository,
    private val sms: SmsRepository,
    private val blocks: BlockRepository,
    private val calls: CallLogRepository,
    private val scheduled: ScheduledRepository,
    private val scope: CoroutineScope,
) {
    private val verrou = Mutex()

    @Volatile
    private var derniereLecture = 0L

    private val memoire: SharedPreferences? by lazy {
        val um = context.getSystemService(UserManager::class.java)
        if (um == null || um.isUserUnlocked) context.getSharedPreferences("finday_commandes", Context.MODE_PRIVATE) else null
    }

    /** Résultat rapporté au serveur ; [motif] seulement pour un échec (FINDAY.md section 15). */
    private class Issue(val etat: String, val motif: String? = null)

    /** Au retour au premier plan : au plus une lecture par minute, la réception Firebase réveille déjà pour le reste. */
    fun surReprise() {
        val maintenant = System.currentTimeMillis()
        if (maintenant - derniereLecture < MINUTE) return
        scope.launch { runCatching { executer() } }
    }

    /**
     * Avis du serveur par la connexion temps réel, ou connexion rouverte Finday ouverte (FINDAY.md
     * section 15) : lecture aussitôt, sans le délai d'une minute de [surReprise]. Le verrou de
     * [executer] range derrière une lecture déjà en cours (réveil Firebase arrivé en même temps),
     * et une commande déjà vue n'est jamais rejouée.
     */
    fun surAvis() {
        scope.launch { runCatching { executer() } }
    }

    /**
     * Lit les commandes en attente et les exécute dans l'ordre. Rend le nombre
     * de commandes réussies. Rien n'est lu si la synchronisation web n'est
     * pas active : l'utilisateur n'a pas consenti à ce que le web commande
     * son téléphone, la commande expirera d'elle-même au bout de 24 h.
     */
    suspend fun executer(): Int = verrou.withLock {
        val memoire = memoire ?: return@withLock 0
        if (!service.syncActive.value || !service.config.value.syncWeb || !internet.connecte()) return@withLock 0
        val cle = internet.cleSynchronisation() ?: return@withLock 0
        derniereLecture = System.currentTimeMillis()

        val liste = internet.api { findayCommandes() }.getOrElse {
            Journal.event("finday_commandes", it.javaClass.simpleName)
            return@withLock 0
        }.commandes.sortedBy { it.creeLe }

        var faites = 0
        for (c in liste) {
            val issue = try {
                traiter(c, cle, memoire)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Une action qui lève (base illisible, rôle retiré entre-temps) ne bloque pas les suivantes.
                Journal.event("finday_commandes", "exception ${e.javaClass.simpleName}")
                consigner(c.id, Issue(ECHEC, MOTIF_ENVOI), memoire)
            }
            if (issue.etat == FAITE) faites++
            rapporter(c.id, issue)
        }
        // Le téléphone a changé : le web doit le voir. Par WorkManager et non par le moteur : appelée depuis
        // un réveil Firebase, cette fonction rend la main au système, qui peut arrêter le processus aussitôt.
        if (faites > 0) MoteurSync.declencher(context)
        faites
    }

    /** Les contrôles de forme et de date précèdent toute action (FINDAY.md section 4). */
    private suspend fun traiter(c: CommandeFinday, cle: ByteArray, memoire: SharedPreferences): Issue {
        memoire.getString(cleCommande(c.id), null)?.let { vu ->
            // Déjà traitée : on ne rejoue jamais. Interrompue en pleine action : on ne sait pas, donc échec.
            return Issue(if (vu == FAITE) FAITE else ECHEC)
        }
        if (System.currentTimeMillis() - c.creeLe > VALIDITE) return consigner(c.id, Issue(ECHEC, MOTIF_REFUSEE), memoire)

        val contenu = try {
            val clair = ouvrir(cle, depuisBase64(c.donnees.trimEnd('=').replace('+', '-').replace('/', '_')), texteVersOctets("Finday-commande:${c.id}"))
            JsonUniChat.parseToJsonElement(octetsVersTexte(clair)).jsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Journal.event("finday_commandes", "illisible")
            return consigner(c.id, Issue(ECHEC, MOTIF_REFUSEE), memoire)
        }
        val commande = FormatCommandes.lire(contenu, System.currentTimeMillis()) ?: run {
            Journal.event("finday_commandes", "refusee")
            return consigner(c.id, Issue(ECHEC, MOTIF_REFUSEE), memoire)
        }
        // La date chiffrée fait foi, pas creeLe : un serveur compromis pourrait resservir
        // une ancienne commande en la disant récente, une fois oubliée par ce téléphone.
        val creee = contenu.entier("d")
        val maintenant = System.currentTimeMillis()
        if (creee == null || maintenant - creee > VALIDITE || creee - maintenant > AVANCE_MAX) {
            Journal.event("finday_commandes", "perimee")
            return consigner(c.id, Issue(ECHEC, MOTIF_REFUSEE), memoire)
        }

        // Écrit avant l'action : si le processus meurt entre l'action et l'écriture du résultat, elle ne repart pas.
        memoire.edit().putString(cleCommande(c.id), EN_COURS).commit()
        val issue = executerCommande(commande, cle)
        // Libellés neutres seulement : ni numéro, ni identifiant de conversation (CDC 17).
        Journal.event("finday_commandes", "${typeDe(commande)} ${issue.etat}${issue.motif?.let { " $it" }.orEmpty()}")
        return consigner(c.id, issue, memoire)
    }

    private fun typeDe(c: CommandeWeb): String = when (c) {
        is CommandeWeb.Sms -> FormatCommandes.SMS
        is CommandeWeb.Etat -> c.type
        is CommandeWeb.Supprimer -> FormatCommandes.SUPPRIMER
        is CommandeWeb.SupprimerMessages -> FormatCommandes.SUPPRIMER_MESSAGES
        is CommandeWeb.Appeler -> FormatCommandes.APPELER
        is CommandeWeb.SupprimerAppels -> FormatCommandes.SUPPRIMER_APPELS
        is CommandeWeb.Programmer -> FormatCommandes.PROGRAMMER
        is CommandeWeb.ModifierProgramme -> FormatCommandes.MODIFIER_PROGRAMME
        is CommandeWeb.AnnulerProgramme -> FormatCommandes.ANNULER_PROGRAMME
        is CommandeWeb.EnvoyerProgramme -> FormatCommandes.ENVOYER_PROGRAMME
    }

    private suspend fun executerCommande(commande: CommandeWeb, cle: ByteArray): Issue = when (commande) {
        is CommandeWeb.Sms -> envoyerSms(commande)
        is CommandeWeb.Etat -> poserEtat(commande, cle)
        is CommandeWeb.Supprimer -> supprimerConversation(commande, cle)
        is CommandeWeb.SupprimerMessages -> supprimerMessages(commande, cle)
        is CommandeWeb.Appeler -> appeler(commande)
        is CommandeWeb.SupprimerAppels -> supprimerAppels(commande)
        is CommandeWeb.Programmer -> programmer(commande)
        is CommandeWeb.ModifierProgramme -> modifierProgramme(commande)
        is CommandeWeb.AnnulerProgramme -> annulerProgramme(commande)
        is CommandeWeb.EnvoyerProgramme -> envoyerProgramme(commande)
    }

    // --- SMS -------------------------------------------------------------------------------

    private suspend fun envoyerSms(commande: CommandeWeb.Sms): Issue {
        val abonnement = abonnementDe(commande.sim)
            // La SIM demandée n'est plus là (carte retirée) : envoyer par une autre ferait partir le SMS d'un numéro non voulu.
            ?: return Issue(ECHEC, MOTIF_SIM)
        return when (smsSender.send(commande.adresses, commande.texte, abonnement)) {
            SendResult.Queued -> {
                // Un navigateur relié peut envoyer des SMS avec cette puce : chaque envoi se voit ici.
                notifier(commande.adresses, R.string.web_sent_notif_title, R.string.web_sent_notif_text)
                Issue(FAITE)
            }
            SendResult.NoPermission -> Issue(ECHEC, MOTIF_PERMISSION)
            else -> Issue(ECHEC, MOTIF_ENVOI)
        }
    }

    /** Identifiant d'abonnement de la SIM voulue ; par défaut quand la commande n'en choisit pas ; null si elle est introuvable. */
    private fun abonnementDe(emplacement: Int?): Int? {
        if (emplacement == null) return sims.defaultSmsSubscriptionId()
        sims.refresh()
        return sims.sims.value.firstOrNull { it.slotIndex + 1 == emplacement }?.subscriptionId
    }

    // --- Conversations ---------------------------------------------------------------------

    /**
     * Fils du téléphone dont l'identifiant publié vaut [c]. Plusieurs fils Android
     * peuvent donner le même (« 034… » et « +261 34… ») : l'index les fond, l'action
     * vaut donc pour tous. Les conversations privées n'ont jamais été publiées : elles
     * ne peuvent pas être désignées. Null si les SMS sont illisibles.
     */
    private suspend fun fils(c: String, cle: ByteArray): List<Conversation>? {
        if (!sms.canRead()) return null
        val liste = withTimeoutOrNull(DELAI_LECTURE) { sms.conversations.filterNotNull().first() } ?: return null
        val cleConversation = FormatBlocs.cleConversation(cle)
        return liste.filter { cv -> !cv.hidden && FormatBlocs.identifiantDe(cv.addresses, cleConversation) == c }
    }

    private suspend fun poserEtat(commande: CommandeWeb.Etat, cle: ByteArray): Issue {
        // Lu et non lu écrivent dans la base SMS d'Android, que seule l'application par défaut peut modifier.
        if (commande.type == FormatCommandes.LU && !sms.isDefault()) return Issue(ECHEC, MOTIF_ROLE)
        val trouves = fils(commande.conversation, cle) ?: return Issue(ECHEC, MOTIF_PERMISSION)
        if (trouves.isEmpty()) return Issue(ECHEC, MOTIF_INTROUVABLE)
        val ids = trouves.map { it.threadId }
        val v = commande.valeur
        when (commande.type) {
            FormatCommandes.LU -> if (v) {
                ids.forEach { sms.markRead(it) }
            } else {
                // Comme le balayage du téléphone : seul le dernier message reçu redevient non lu.
                sms.markUnread(trouves.maxBy { it.date }.threadId)
            }
            FormatCommandes.EPINGLER -> sms.setPinned(ids, v)
            FormatCommandes.ARCHIVER -> sms.setArchived(ids, v)
            FormatCommandes.SOURDINE -> sms.setMuted(ids, if (v) Long.MAX_VALUE else 0L)
            FormatCommandes.INDESIRABLE -> sms.setSpam(ids, v)
            FormatCommandes.BLOQUER -> {
                // Tous les correspondants : bloquer un groupe, c'est ne plus rien recevoir de ses membres.
                val adresses = trouves.flatMap { it.addresses }.filter { it.isNotBlank() }.distinctBy { PhoneNumbers.key(it) }
                adresses.forEach { if (v) blocks.block(it) else blocks.unblock(it) }
            }
            else -> return Issue(ECHEC, MOTIF_REFUSEE)
        }
        return Issue(FAITE)
    }

    private suspend fun supprimerConversation(commande: CommandeWeb.Supprimer, cle: ByteArray): Issue {
        if (!sms.isDefault()) return Issue(ECHEC, MOTIF_ROLE)
        val trouves = fils(commande.conversation, cle) ?: return Issue(ECHEC, MOTIF_PERMISSION)
        if (trouves.isEmpty()) return Issue(ECHEC, MOTIF_INTROUVABLE)
        val n = sms.deleteThreads(trouves.map { it.threadId })
        return if (n > 0) Issue(FAITE) else Issue(ECHEC, MOTIF_ENVOI)
    }

    private suspend fun supprimerMessages(commande: CommandeWeb.SupprimerMessages, cle: ByteArray): Issue {
        if (!sms.isDefault()) return Issue(ECHEC, MOTIF_ROLE)
        val trouves = fils(commande.conversation, cle) ?: return Issue(ECHEC, MOTIF_PERMISSION)
        if (trouves.isEmpty()) return Issue(ECHEC, MOTIF_INTROUVABLE)
        // Le fil de chaque message est vérifié à la suppression : un identifiant d'une autre conversation ne correspond à rien.
        val n = sms.deleteMessagesByKey(trouves.map { it.threadId }, commande.ids)
        return if (n > 0) Issue(FAITE) else Issue(ECHEC, MOTIF_INTROUVABLE)
    }

    // --- Appels ----------------------------------------------------------------------------

    /**
     * Compose le numéro sur le téléphone, avec la SIM voulue. Par Telecom
     * uniquement : ouvrir le clavier, comme le fait le pavé faute d'autorisation,
     * est impossible depuis l'arrière-plan et n'aurait pas de sens à distance.
     */
    @SuppressLint("MissingPermission")
    private fun appeler(commande: CommandeWeb.Appeler): Issue {
        if (!Perms.granted(context, android.Manifest.permission.CALL_PHONE)) return Issue(ECHEC, MOTIF_PERMISSION)
        // Un numéro d'urgence ne se compose pas à distance : un navigateur ne doit pas pouvoir déclencher les secours.
        if (urgence(commande.numero)) return Issue(ECHEC, MOTIF_REFUSEE)
        val telecom = context.getSystemService(TelecomManager::class.java) ?: return Issue(ECHEC, MOTIF_ENVOI)
        val extras = Bundle()
        if (commande.sim != null) {
            sims.refresh()
            val compte = sims.sims.value.firstOrNull { it.slotIndex + 1 == commande.sim }?.account
                ?: return Issue(ECHEC, MOTIF_SIM)
            extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, compte)
        }
        val ok = runCatching { telecom.placeCall(Uri.fromParts("tel", commande.numero, null), extras) }.isSuccess
        if (!ok) return Issue(ECHEC, MOTIF_ENVOI)
        notifier(listOf(commande.numero), R.string.web_call_notif_title, R.string.web_call_notif_text)
        return Issue(FAITE)
    }

    /** En cas de doute, on refuse : mieux vaut un appel à passer à la main qu'un appel aux secours non voulu. */
    private fun urgence(numero: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            return runCatching { android.telephony.PhoneNumberUtils.isEmergencyNumber(numero) }.getOrDefault(true)
        }
        val tm = context.getSystemService(TelephonyManager::class.java) ?: return true
        return runCatching { tm.isEmergencyNumber(numero) }.getOrDefault(true)
    }

    private suspend fun supprimerAppels(commande: CommandeWeb.SupprimerAppels): Issue {
        // Android ne laisse modifier le journal d'appels qu'à l'application Téléphone par défaut (AccesParRole).
        if (!Roles.isDefaultDialer(context)) return Issue(ECHEC, MOTIF_ROLE)
        if (!calls.canWrite()) return Issue(ECHEC, MOTIF_PERMISSION)
        val n = calls.delete(commande.ids)
        return if (n > 0) Issue(FAITE) else Issue(ECHEC, MOTIF_INTROUVABLE)
    }

    // --- SMS programmés (FINDAY.md section 16) -----------------------------------------------

    private suspend fun programmer(commande: CommandeWeb.Programmer): Issue {
        // L'envoi aura lieu plus tard, Finday fermée : sans l'autorisation d'envoyer, il échouerait sans témoin.
        if (!Perms.granted(context, android.Manifest.permission.SEND_SMS)) return Issue(ECHEC, MOTIF_PERMISSION)
        val abonnement = abonnementDe(commande.sim) ?: return Issue(ECHEC, MOTIF_SIM)
        // Comme l'écran de conversation : le fil est retrouvé ou créé, pour que l'envoi s'y range.
        val fil = sms.threadIdFor(commande.adresses)
        scheduled.schedule(fil, commande.adresses, commande.texte, abonnement, commande.quand)
        notifier(commande.adresses, R.string.web_sched_notif_title, R.string.web_sched_notif_text)
        return Issue(FAITE)
    }

    /** Envoi programmé encore ouvert (ni envoyé ni effacé) ; null s'il n'existe plus. */
    private suspend fun programme(id: Long): com.finday.app.data.schedule.Scheduled? =
        withTimeoutOrNull(DELAI_LECTURE) { scheduled.observe().first() }?.firstOrNull { it.id == id }

    private suspend fun modifierProgramme(commande: CommandeWeb.ModifierProgramme): Issue {
        programme(commande.id) ?: return Issue(ECHEC, MOTIF_INTROUVABLE)
        scheduled.update(commande.id, commande.texte, commande.quand)
        return Issue(FAITE)
    }

    private suspend fun annulerProgramme(commande: CommandeWeb.AnnulerProgramme): Issue {
        programme(commande.id) ?: return Issue(ECHEC, MOTIF_INTROUVABLE)
        scheduled.cancel(commande.id)
        return Issue(FAITE)
    }

    private suspend fun envoyerProgramme(commande: CommandeWeb.EnvoyerProgramme): Issue {
        val p = programme(commande.id) ?: return Issue(ECHEC, MOTIF_INTROUVABLE)
        if (!scheduled.sendNow(commande.id)) return Issue(ECHEC, MOTIF_ENVOI)
        // Un SMS qui part sur demande du web se voit sur le téléphone, comme un envoi direct.
        notifier(p.addresses, R.string.web_sent_notif_title, R.string.web_sent_notif_text)
        return Issue(FAITE)
    }

    // --- Commun ----------------------------------------------------------------------------

    private fun cleCommande(id: String) = "c_$id"

    /** Un SMS envoyé ou un appel lancé depuis le web se voit sur le téléphone : un navigateur détourné se repère ainsi. */
    private fun notifier(adresses: List<String>, titre: Int, texteRes: Int) {
        if (!Perms.granted(context, Perms.NOTIFICATIONS) || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CANAL, context.getString(R.string.web_sent_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val index = context.app.contacts.index.value
        val noms = adresses.joinToString(", ") { a -> index.find(a)?.name ?: PhoneNumbers.pretty(a) }
        val ouvrir = PendingIntent.getActivity(
            context,
            CODE_OUVERTURE,
            Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_INTERNET)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val texte = context.getString(texteRes, noms)
        val n = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(titre))
            .setContentText(texte)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texte))
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .build()
        // Un identifiant par action : plusieurs envois depuis le web restent tous visibles.
        runCatching { NotificationManagerCompat.from(context).notify(com.finday.app.NotificationIds.webCommand(System.currentTimeMillis()), n) }
    }

    private fun consigner(id: String, issue: Issue, memoire: SharedPreferences): Issue {
        val e = memoire.edit().putString(cleCommande(id), issue.etat).putLong("t_$id", System.currentTimeMillis())
        // Les plus vieilles entrées partent : une commande ne vit que 24 h côté serveur.
        val limite = System.currentTimeMillis() - 3 * VALIDITE
        memoire.all.forEach { (k, v) ->
            if (k.startsWith("t_") && v is Long && v < limite) e.remove(k).remove("c_" + k.removePrefix("t_"))
        }
        e.commit()
        return issue
    }

    /** Le serveur apprend le résultat ; en cas d'échec réseau, la commande revient à la lecture suivante et n'est pas rejouée. */
    private suspend fun rapporter(id: String, issue: Issue) {
        val motif = issue.motif?.takeIf { issue.etat == ECHEC }
        var r = internet.api { findayResultat(id, ResultatCommande(issue.etat, motif)) }
        // Serveur pas encore mis à jour : son schéma strict refuse le champ inconnu. Le résultat seul vaut mieux
        // qu'une commande laissée en attente, que le web prendrait pour un téléphone injoignable.
        if (motif != null && (r.exceptionOrNull() as? ErreurServeur)?.statut == 400) {
            r = internet.api { findayResultat(id, ResultatCommande(issue.etat)) }
        }
        r.onFailure { Journal.event("finday_commandes", "resultat : ${it.javaClass.simpleName}") }
    }

    private companion object {
        const val FAITE = "faite"
        const val ECHEC = "echec"

        /** Valeur consignée pendant l'action ; « envoi » depuis les premières versions, gardée pour les entrées déjà écrites. */
        const val EN_COURS = "envoi"
        const val MOTIF_ROLE = "role"
        const val MOTIF_PERMISSION = "permission"
        const val MOTIF_INTROUVABLE = "introuvable"
        const val MOTIF_SIM = "sim"
        const val MOTIF_REFUSEE = "refusee"
        const val MOTIF_ENVOI = "envoi"
        const val MINUTE = 60_000L
        const val VALIDITE = 24 * 60 * 60 * 1000L
        const val DELAI_LECTURE = 20_000L

        /** Écart d'horloge toléré entre le navigateur et le téléphone. */
        const val AVANCE_MAX = 5 * 60 * 1000L
        const val CANAL = com.finday.app.Channels.WEB_SENT

        /** Code de requête de l'intention d'ouverture, commun à tous les avis d'envoi (ce n'est pas un identifiant de notification). */
        const val CODE_OUVERTURE = 4200
    }
}
