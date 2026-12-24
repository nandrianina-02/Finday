package com.finday.app.core.agent

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.UserManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.finday.app.BuildConfig
import com.finday.app.MainActivity
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.core.system.Perms
import com.finday.app.core.update.Changelog
import com.finday.app.core.update.ChangelogText
import com.finday.app.core.update.Updates
import com.finday.app.unichat.EtatCompte
import com.finday.app.sync.ServiceFinday
import com.finday.app.unichat.Internet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.TimeUnit

/** Ce que propose le bouton sous un message de l'agent. */
enum class ActionAgent { AUCUNE, MISE_A_JOUR, NOUVEAUTES, LIEN }

/** Un message officiel de Finday. date : millisecondes depuis 1970. */
@Serializable
data class MessageAgent(
    val id: String,
    val date: Long,
    val texte: String,
    val action: ActionAgent = ActionAgent.AUCUNE,
    val lien: String? = null,
    val lu: Boolean = false,
)

/**
 * L'agent « Finday » : un expéditeur officiel auquel on ne répond pas, comme
 * les messages de service des opérateurs. Il annonce les mises à jour, les
 * nouveautés de la version installée et les annonces publiées par l'équipe.
 *
 * Il n'existe que pour un compte de messagerie Internet connecté : c'est
 * l'accord de l'utilisateur pour que Finday utilise le réseau (CDC 17).
 * Les annonces viennent du serveur d'UniChat (administration, onglet Finday) ;
 * la requête ne porte aucune donnée personnelle. La version installée est
 * comparée à la version minimale de la configuration à distance.
 * Les messages sont gardés sur l'appareil, ils restent lisibles hors ligne.
 */
class AgentFinday(
    private val context: Context,
    private val internet: Internet,
    private val service: ServiceFinday,
    private val scope: CoroutineScope,
) {

    private val fichier = File(context.filesDir, "agent_finday.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val verrou = Mutex()

    private val _messages = MutableStateFlow<List<MessageAgent>>(emptyList())

    /** Du plus ancien au plus récent. */
    val messages: StateFlow<List<MessageAgent>> = _messages.asStateFlow()

    /** Messages visibles : vides tant que la messagerie Internet n'est pas connectée. */
    val visibles: Flow<List<MessageAgent>> =
        combine(_messages, internet.etat) { liste, etat -> if (etat is EtatCompte.Connecte) liste else emptyList() }

    // Lu seulement après le premier déverrouillage (charger) : avant, ce stockage est fermé (CDC 19).
    private val memoire by lazy { context.getSharedPreferences("agent_finday", Context.MODE_PRIVATE) }

    private val _archivee = MutableStateFlow(false)

    /** Discussion rangée dans les archives ; un nouveau message l'en sort, comme pour un SMS. */
    val archivee: StateFlow<Boolean> = _archivee.asStateFlow()

    private val _sourdine = MutableStateFlow(false)

    /** Notifications coupées : les messages arrivent sans prévenir. */
    val sourdine: StateFlow<Boolean> = _sourdine.asStateFlow()

    fun archiver(oui: Boolean) {
        memoire.edit().putBoolean(CLE_ARCHIVE, oui).apply()
        _archivee.value = oui
    }

    fun mettreEnSourdine(oui: Boolean) {
        memoire.edit().putBoolean(CLE_SOURDINE, oui).apply()
        _sourdine.value = oui
        if (oui) runCatching { NotificationManagerCompat.from(context).cancel(NOTIF_ID) }
    }

    /**
     * Efface la discussion. Les identifiants effacés sont retenus : sans eux, le
     * message de bienvenue et les annonces déjà lues reviendraient à la lecture suivante.
     */
    fun effacer() {
        scope.launch {
            verrou.withLock {
                charger()
                if (!charge) return@withLock
                val effaces = (memoire.getStringSet(CLE_EFFACES, emptySet()).orEmpty() + _messages.value.map { it.id })
                    .toList().takeLast(MAX_EFFACES).toSet()
                memoire.edit().putStringSet(CLE_EFFACES, effaces).apply()
                enregistrer(emptyList())
            }
            runCatching { NotificationManagerCompat.from(context).cancel(NOTIF_ID) }
        }
    }

    private var derniereLecture = 0L

    /** Vrai une fois le fichier lu : avant, toute écriture effacerait les messages gardés. */
    private var charge = false

    init {
        scope.launch { verrou.withLock { charger() } }
    }

    /**
     * Lit les messages gardés. Le stockage de l'application est fermé avant
     * le premier déverrouillage (CDC 19) : on attend alors une prochaine fois.
     */
    private suspend fun charger() {
        if (charge) return
        val um = context.getSystemService(UserManager::class.java)
        if (um != null && !um.isUserUnlocked) return
        _messages.value = withContext(Dispatchers.IO) {
            runCatching {
                if (fichier.exists()) json.decodeFromString(ListSerializer(MessageAgent.serializer()), fichier.readText()) else emptyList()
            }.getOrDefault(emptyList())
        }
        _archivee.value = memoire.getBoolean(CLE_ARCHIVE, false)
        _sourdine.value = memoire.getBoolean(CLE_SOURDINE, false)
        charge = true
    }

    /** Au retour au premier plan : au plus une lecture toutes les 30 minutes. */
    fun surReprise() {
        val maintenant = System.currentTimeMillis()
        if (maintenant - derniereLecture < 30 * 60_000L) return
        derniereLecture = maintenant
        scope.launch { runCatching { actualiser() } }
    }

    /**
     * Ajoute les messages nouveaux : bienvenue, nouveautés de la version
     * installée, mise à jour disponible, annonces publiées. Rend le nombre
     * de messages ajoutés ; une notification les signale.
     */
    suspend fun actualiser(): Int = verrou.withLock {
        charger()
        if (!charge || internet.etat.value !is EtatCompte.Connecte) return 0
        val connus = _messages.value.map { it.id }.toHashSet()
        connus += memoire.getStringSet(CLE_EFFACES, emptySet()).orEmpty()
        val nouveaux = mutableListOf<MessageAgent>()
        val maintenant = System.currentTimeMillis()

        if ("bienvenue" !in connus) {
            nouveaux += MessageAgent("bienvenue", maintenant, context.getString(R.string.agent_welcome))
        }
        // Nouveautés : seulement après une mise à jour, pas à la première installation.
        val versionVue = memoire.getInt("version_vue", 0)
        val idNouveautes = "nouveautes-${BuildConfig.VERSION_CODE}"
        if (versionVue in 1 until BuildConfig.VERSION_CODE && idNouveautes !in connus) {
            val points = Changelog.entries.firstOrNull()?.let { ChangelogText.lines(context.getString(it.items)) }.orEmpty().take(4)
            val texte = buildString {
                append(context.getString(R.string.agent_updated, BuildConfig.VERSION_NAME))
                points.forEach { append("\n– ").append(it) }
            }
            nouveaux += MessageAgent(idNouveautes, maintenant, texte, ActionAgent.NOUVEAUTES)
        }
        memoire.edit().putInt("version_vue", BuildConfig.VERSION_CODE).apply()

        // La version Google Play est mise à jour par le Play Store, au rythme de ses examens :
        // annoncer la dernière version de GitHub y promettrait une mise à jour encore absente.
        if (BuildConfig.MISE_A_JOUR_INTEGREE) Updates.fetch(context)?.takeIf { it.isNewer }?.let { r ->
            val id = "maj-${r.versionCode}"
            if (id !in connus) nouveaux += MessageAgent(id, maintenant, context.getString(R.string.agent_update_available, r.versionName), ActionAgent.MISE_A_JOUR)
        }

        // Rapport d'appareil et configuration (au plus une fois par jour) : la version minimale s'y lit.
        runCatching { service.actualiser() }
        val versionMin = service.config.value.versionMin
        if (versionMin > BuildConfig.VERSION_CODE) {
            // Identifiant stable par versionMin : une seule alerte, tant que l'exigence ne change pas.
            val id = "maj-requise-$versionMin"
            if (id !in connus) nouveaux += MessageAgent(id, maintenant, context.getString(R.string.agent_update_required), ActionAgent.MISE_A_JOUR)
        }

        lireAnnonces().filter { it.id !in connus }.forEach { nouveaux += it }

        if (nouveaux.isEmpty()) return 0
        val liste = (_messages.value + nouveaux).sortedBy { it.date }.takeLast(MAX_MESSAGES)
        enregistrer(liste)
        // Un nouveau message sort la discussion des archives : une annonce ne doit pas passer inaperçue.
        if (_archivee.value) archiver(false)
        if (!_sourdine.value) notifier(nouveaux)
        Journal.event("agent_finday", "${nouveaux.size} nouveaux")
        nouveaux.size
    }

    fun marquerLus() {
        if (_messages.value.none { !it.lu }) return
        scope.launch {
            verrou.withLock {
                charger()
                if (charge) enregistrer(_messages.value.map { it.copy(lu = true) })
            }
            runCatching { NotificationManagerCompat.from(context).cancel(NOTIF_ID) }
        }
    }

    private suspend fun enregistrer(liste: List<MessageAgent>) {
        _messages.value = liste
        withContext(Dispatchers.IO) { runCatching { fichier.writeText(json.encodeToString(ListSerializer(MessageAgent.serializer()), liste)) } }
    }

    /**
     * Annonces publiées depuis l'administration d'UniChat (onglet Finday, voir
     * annonces/LISEZMOI.md). Le serveur ne rend que celles pour tous et celles
     * qui visent ce compte ; ici ne restent que celles de cette version. Le
     * texte suit la langue de l'application, le français à défaut.
     */
    private suspend fun lireAnnonces(): List<MessageAgent> {
        val reponse = internet.api { findayAnnonces() }.getOrElse {
            Journal.event("agent_finday", "annonces illisibles : ${it.javaClass.simpleName}")
            return emptyList()
        }
        val langue = context.resources.configuration.locales[0].language
        return reponse.annonces.mapNotNull { a ->
            if (a.versionMin != null && BuildConfig.VERSION_CODE < a.versionMin) return@mapNotNull null
            if (a.versionMax != null && BuildConfig.VERSION_CODE > a.versionMax) return@mapNotNull null
            val texte = when (langue) {
                "en" -> a.texte.en
                "mg" -> a.texte.mg
                else -> null
            }?.takeIf { it.isNotBlank() } ?: a.texte.fr.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val lien = a.lien?.takeIf { it.startsWith("https://") }
            MessageAgent("annonce-${a.id}", a.date, texte, if (lien != null) ActionAgent.LIEN else ActionAgent.AUCUNE, lien)
        }
    }

    private fun notifier(nouveaux: List<MessageAgent>) {
        if (!Perms.granted(context, Perms.NOTIFICATIONS) || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CANAL, context.getString(R.string.agent_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val ouvrir = PendingIntent.getActivity(
            context,
            NOTIF_ID,
            Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_AGENT)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val dernier = nouveaux.last()
        val n = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.agent_name))
            .setContentText(dernier.texte.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(dernier.texte))
            .setNumber(_messages.value.count { !it.lu })
            .setContentIntent(ouvrir)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIF_ID, n) }
    }

    companion object {
        private const val CANAL = com.finday.app.Channels.AGENT
        private const val NOTIF_ID = com.finday.app.NotificationIds.AGENT
        private const val TRAVAIL = "agent-finday"
        private const val MAX_MESSAGES = 100
        private const val MAX_EFFACES = 300
        private const val CLE_ARCHIVE = "archivee"
        private const val CLE_SOURDINE = "sourdine"
        private const val CLE_EFFACES = "effaces"

        /** Identifiant de la ligne de l'agent dans la liste des conversations : aucun fil SMS ne le porte. */
        const val FIL = Long.MIN_VALUE + 7

        /**
         * Relève de secours toutes les deux heures, avec réseau et batterie non faible. Le réveil
         * principal est le message Firebase envoyé à chaque annonce et à chaque nouvelle version ;
         * mais sans lui (clé de réveil absente, notifications Internet coupées), c'est la seule
         * façon d'annoncer une version avec Finday fermée. La relève est légère : une lecture
         * de la fiche de version et des annonces.
         */
        fun planifier(context: Context) {
            val requete = PeriodicWorkRequestBuilder<AgentWorker>(2, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(TRAVAIL, ExistingPeriodicWorkPolicy.UPDATE, requete)
        }

        fun annuler(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(TRAVAIL)
        }
    }
}

/** Relève périodique de l'agent ; sans effet tant que la messagerie Internet n'est pas connectée. */
class AgentWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        runCatching { applicationContext.app.agent.actualiser() }
        return Result.success()
    }
}
