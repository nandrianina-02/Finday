package com.finday.app.sync

import com.finday.app.core.system.Perms
import com.finday.app.app
import com.finday.app.R
import com.finday.app.MainActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.NotificationCompat
import android.content.Intent
import android.app.PendingIntent
import android.app.NotificationManager
import android.app.NotificationChannel
import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import com.finday.app.core.log.Journal
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.sim.SimRepository
import com.finday.app.data.sms.SendResult
import com.finday.app.data.sms.SmsSender
import com.finday.app.unichat.Internet
import com.finday.app.unichat.chiffrement.depuisBase64
import com.finday.app.unichat.chiffrement.octetsVersTexte
import com.finday.app.unichat.chiffrement.ouvrir
import com.finday.app.unichat.chiffrement.texteVersOctets
import com.finday.app.unichat.donnees.CommandeFinday
import com.finday.app.unichat.donnees.JsonUniChat
import com.finday.app.unichat.donnees.ResultatCommande
import com.finday.app.unichat.donnees.entier
import com.finday.app.unichat.donnees.texte
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Commandes envoyées par UniChat web au téléphone (FINDAY.md section 4) : pour
 * l'instant, un SMS à envoyer avec la SIM choisie, ou la SIM par défaut. Le contenu arrive
 * chiffré par la clé de synchronisation ; le serveur ne sait pas ce qu'il
 * transporte.
 *
 * Un SMS ne doit partir qu'une fois, même si le serveur ne reçoit pas le
 * résultat : l'identifiant de chaque commande est consigné avant l'envoi,
 * et une commande déjà vue n'est plus jamais renvoyée.
 */
class CommandesWeb(
    private val context: Context,
    private val internet: Internet,
    private val service: ServiceFinday,
    private val moteur: MoteurSync,
    private val smsSender: SmsSender,
    private val sims: SimRepository,
    private val scope: CoroutineScope,
) {
    private val verrou = Mutex()

    @Volatile
    private var derniereLecture = 0L

    private val memoire: SharedPreferences? by lazy {
        val um = context.getSystemService(UserManager::class.java)
        if (um == null || um.isUserUnlocked) context.getSharedPreferences("finday_commandes", Context.MODE_PRIVATE) else null
    }

    /** Au retour au premier plan : au plus une lecture par minute, la réception Firebase réveille déjà pour le reste. */
    fun surReprise() {
        val maintenant = System.currentTimeMillis()
        if (maintenant - derniereLecture < MINUTE) return
        scope.launch { runCatching { executer() } }
    }

    /**
     * Lit les commandes en attente et les exécute dans l'ordre. Rend le nombre
     * de SMS confiés à Android. Rien n'est lu si la synchronisation web n'est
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

        var envoyes = 0
        for (c in liste) {
            val resultat = traiter(c, cle, memoire)
            if (resultat == FAITE) envoyes++
            rapporter(c.id, resultat)
        }
        // La conversation change : le web doit voir le message envoyé. Par WorkManager et non par le moteur : appelée
        // depuis un réveil Firebase, cette fonction rend la main au système, qui peut arrêter le processus aussitôt.
        if (envoyes > 0) MoteurSync.declencher(context)
        envoyes
    }

    /** "faite" ou "echec". Les contrôles de forme et de date précèdent tout envoi (FINDAY.md section 4). */
    private suspend fun traiter(c: CommandeFinday, cle: ByteArray, memoire: SharedPreferences): String {
        memoire.getString(cleCommande(c.id), null)?.let { vu ->
            // Déjà traitée : on ne renvoie jamais. Interrompue en plein envoi : on ne sait pas, donc échec.
            return if (vu == FAITE) FAITE else ECHEC
        }
        if (System.currentTimeMillis() - c.creeLe > VALIDITE) return consigner(c.id, ECHEC, memoire)

        val contenu = try {
            val clair = ouvrir(cle, depuisBase64(c.donnees.trimEnd('=').replace('+', '-').replace('/', '_')), texteVersOctets("Finday-commande:${c.id}"))
            JsonUniChat.parseToJsonElement(octetsVersTexte(clair)).jsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Journal.event("finday_commandes", "illisible")
            return consigner(c.id, ECHEC, memoire)
        }
        val commande = lireSms(contenu) ?: return consigner(c.id, ECHEC, memoire).also { Journal.event("finday_commandes", "refusee") }
        // La date chiffrée fait foi, pas creeLe : un serveur compromis pourrait resservir
        // une ancienne commande en la disant récente, une fois oubliée par ce téléphone.
        val creee = contenu.entier("d")
        val maintenant = System.currentTimeMillis()
        if (creee == null || maintenant - creee > VALIDITE || creee - maintenant > AVANCE_MAX) {
            Journal.event("finday_commandes", "perimee")
            return consigner(c.id, ECHEC, memoire)
        }

        // Écrit avant l'envoi : si le processus meurt entre l'envoi et l'écriture du résultat, la commande ne repart pas.
        memoire.edit().putString(cleCommande(c.id), ENVOI).commit()
        val abonnement = abonnementDe(commande.sim) ?: run {
            // La SIM demandée n'est plus là (carte retirée) : envoyer par une autre ferait partir le SMS d'un numéro non voulu.
            Journal.event("finday_commandes", "sim absente")
            return consigner(c.id, ECHEC, memoire)
        }
        val envoi = smsSender.send(commande.adresses, commande.texte, abonnement)
        val etat = if (envoi == SendResult.Queued) FAITE else ECHEC
        Journal.event("finday_commandes", etat)
        // Un navigateur relié peut envoyer des SMS avec cette puce : chaque envoi se voit ici.
        if (etat == FAITE) notifierEnvoi(commande.adresses)
        return consigner(c.id, etat, memoire)
    }

    /**
     * { v: 1, type: "sms", a: [...], t }. Toute autre forme est refusée : le
     * téléphone n'exécute que ce qu'il comprend exactement.
     */
    private class CommandeSms(val adresses: List<String>, val texte: String, val sim: Int?)

    /** Identifiant d'abonnement de la SIM voulue ; par défaut quand la commande n'en choisit pas ; null si elle est introuvable. */
    private fun abonnementDe(emplacement: Int?): Int? {
        if (emplacement == null) return sims.defaultSmsSubscriptionId()
        sims.refresh()
        return sims.sims.value.firstOrNull { it.slotIndex + 1 == emplacement }?.subscriptionId
    }

    private fun lireSms(o: JsonObject): CommandeSms? {
        if (o.entier("v") != 1L || o.texte("type") != "sms") return null
        val adresses = (o["a"] as? JsonArray)
            ?.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim() ?: return null }
            ?: return null
        val texte = o.texte("t")
        if (adresses.isEmpty() || adresses.size > ADRESSES_MAX || texte.isBlank() || texte.length > TEXTE_MAX) return null
        // Un SMS ne part que vers un numéro : pas vers un expéditeur alphanumérique.
        if (adresses.any { it.length > 32 || !PhoneNumbers.isDialable(it) }) return null
        // `sim` : emplacement à partir de 1 (FINDAY.md section 4). Présent mais invalide : refusé, pas ignoré.
        val sim = if (o.containsKey("sim")) (o.entier("sim")?.takeIf { it in 1..SIM_MAX } ?: return null).toInt() else null
        return CommandeSms(adresses.distinct(), texte, sim)
    }

    private fun cleCommande(id: String) = "c_$id"

    private fun notifierEnvoi(adresses: List<String>) {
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
        val texte = context.getString(R.string.web_sent_notif_text, noms)
        val n = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.web_sent_notif_title))
            .setContentText(texte)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texte))
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .build()
        // Un identifiant par envoi : plusieurs SMS envoyés depuis le web restent tous visibles.
        runCatching { NotificationManagerCompat.from(context).notify(com.finday.app.NotificationIds.webCommand(System.currentTimeMillis()), n) }
    }

    private fun consigner(id: String, etat: String, memoire: SharedPreferences): String {
        val e = memoire.edit().putString(cleCommande(id), etat).putLong("t_$id", System.currentTimeMillis())
        // Les plus vieilles entrées partent : une commande ne vit que 24 h côté serveur.
        val limite = System.currentTimeMillis() - 3 * VALIDITE
        memoire.all.forEach { (k, v) ->
            if (k.startsWith("t_") && v is Long && v < limite) e.remove(k).remove("c_" + k.removePrefix("t_"))
        }
        e.commit()
        return etat
    }

    /** Le serveur apprend le résultat ; en cas d'échec réseau, la commande revient à la lecture suivante et n'est pas renvoyée. */
    private suspend fun rapporter(id: String, etat: String) {
        internet.api { findayResultat(id, ResultatCommande(etat)) }
            .onFailure { Journal.event("finday_commandes", "resultat : ${it.javaClass.simpleName}") }
    }

    private companion object {
        const val FAITE = "faite"
        const val ECHEC = "echec"
        const val ENVOI = "envoi"
        const val MINUTE = 60_000L
        const val VALIDITE = 24 * 60 * 60 * 1000L
        const val SIM_MAX = 4L
        const val ADRESSES_MAX = 10
        const val TEXTE_MAX = 1600
        /** Écart d'horloge toléré entre le navigateur et le téléphone. */
        const val AVANCE_MAX = 5 * 60 * 1000L
        const val CANAL = "envois_web"
        /** Code de requête de l'intention d'ouverture, commun à tous les avis d'envoi (ce n'est pas un identifiant de notification). */
        const val CODE_OUVERTURE = 4200
    }
}
