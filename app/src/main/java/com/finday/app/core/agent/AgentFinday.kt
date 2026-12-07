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
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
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
 * Aucune donnée n'est envoyée : seule une fiche publique est lue sur GitHub.
 * Les messages sont gardés sur l'appareil, ils restent lisibles hors ligne.
 */
class AgentFinday(private val context: Context, private val internet: Internet, private val scope: CoroutineScope) {

    private val fichier = File(context.filesDir, "agent_finday.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val verrou = Mutex()

    private val _messages = MutableStateFlow<List<MessageAgent>>(emptyList())

    /** Du plus ancien au plus récent. */
    val messages: StateFlow<List<MessageAgent>> = _messages.asStateFlow()

    /** Messages visibles : vides tant que la messagerie Internet n'est pas connectée. */
    val visibles: Flow<List<MessageAgent>> =
        combine(_messages, internet.etat) { liste, etat -> if (etat is EtatCompte.Connecte) liste else emptyList() }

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
        val nouveaux = mutableListOf<MessageAgent>()
        val maintenant = System.currentTimeMillis()
        val memoire = context.getSharedPreferences("agent_finday", Context.MODE_PRIVATE)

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

        Updates.fetch(context)?.takeIf { it.isNewer }?.let { r ->
            val id = "maj-${r.versionCode}"
            if (id !in connus) nouveaux += MessageAgent(id, maintenant, context.getString(R.string.agent_update_available, r.versionName), ActionAgent.MISE_A_JOUR)
        }

        lireAnnonces().filter { it.id !in connus }.forEach { nouveaux += it }

        if (nouveaux.isEmpty()) return 0
        val liste = (_messages.value + nouveaux).sortedBy { it.date }.takeLast(MAX_MESSAGES)
        enregistrer(liste)
        notifier(nouveaux)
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
     * Annonces publiées dans le dépôt (annonces/annonces.json, voir
     * annonces/LISEZMOI.md). Le texte suit la langue de l'application,
     * le français à défaut.
     */
    private suspend fun lireAnnonces(): List<MessageAgent> = withContext(Dispatchers.IO) {
        runCatching {
            val c = (URL(ANNONCES).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", "Finday")
                useCaches = false
            }
            try {
                if (c.responseCode !in 200..299) return@runCatching emptyList()
                val racine = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                val tableau = racine.optJSONArray("messages") ?: return@runCatching emptyList()
                val langue = context.resources.configuration.locales[0].language
                (0 until tableau.length()).mapNotNull { i ->
                    val m = tableau.optJSONObject(i) ?: return@mapNotNull null
                    val id = m.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    if (BuildConfig.VERSION_CODE < m.optInt("versionMin", 0)) return@mapNotNull null
                    val max = m.optInt("versionMax", Int.MAX_VALUE)
                    if (BuildConfig.VERSION_CODE > max) return@mapNotNull null
                    val textes = m.optJSONObject("texte") ?: return@mapNotNull null
                    val texte = textes.optString(langue).ifBlank { textes.optString("fr") }.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val date = runCatching { Instant.parse(m.optString("date")).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
                    val lien = m.optString("lien").takeIf { it.startsWith("https://") }
                    MessageAgent("annonce-$id", date, texte, if (lien != null) ActionAgent.LIEN else ActionAgent.AUCUNE, lien)
                }
            } finally {
                c.disconnect()
            }
        }.onFailure { Journal.event("agent_finday", "annonces illisibles : ${it.javaClass.simpleName}") }
            .getOrDefault(emptyList())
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
        private const val ANNONCES = "https://raw.githubusercontent.com/nandrianina-02/Finday/main/annonces/annonces.json"
        private const val CANAL = "agent_finday"
        private const val NOTIF_ID = 9
        private const val TRAVAIL = "agent-finday"
        private const val MAX_MESSAGES = 100

        /** Identifiant de la ligne de l'agent dans la liste des conversations : aucun fil SMS ne le porte. */
        const val FIL = Long.MIN_VALUE + 7

        /** Lecture toutes les six heures, seulement avec réseau. */
        fun planifier(context: Context) {
            val requete = PeriodicWorkRequestBuilder<AgentWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(TRAVAIL, ExistingPeriodicWorkPolicy.KEEP, requete)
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
