package com.finday.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.finday.app.core.db.FindayDatabase
import com.finday.app.core.log.Journal
import com.finday.app.core.prefs.Preferences
import com.finday.app.data.block.BlockRepository
import com.finday.app.data.calls.CallLogRepository
import com.finday.app.data.contacts.ContactsRepository
import com.finday.app.data.sim.SimRepository
import com.finday.app.data.sms.SmsRepository
import com.finday.app.data.sms.SmsSender
import com.finday.app.sms.MessageNotifier
import com.finday.app.telecom.CallNotifier
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Assemblage des dépendances, sans bibliothèque d'injection : l'application
 * reste légère (CDC 19) et chaque dépôt est créé une seule fois.
 */
class AppContainer(val context: Context) {
    /**
     * Portée de toute l'application. Sans gestionnaire, une exception non rattrapée dans
     * l'une de ses tâches (base illisible, rôle SMS retiré entre-temps) ferait planter le
     * processus entier, réception des SMS comprise. Le SupervisorJob isole déjà les tâches
     * entre elles ; le gestionnaire note le type de l'exception, jamais son message qui peut
     * porter un numéro ou un texte (CDC 17), et prépare le rapport de plantage facultatif.
     */
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e ->
            Journal.error("portee_application", e)
            com.finday.app.core.crash.Plantages.signaler(e)
        },
    )
    val prefs = Preferences(context)
    val db = FindayDatabase.create(context)
    val sims = SimRepository(context)
    val contacts = ContactsRepository(context, scope)
    val calls = CallLogRepository(context, contacts)
    val blocks = BlockRepository(context, db)
    val sms = SmsRepository(context, db, contacts, blocks, prefs, scope)
    val smsSender = SmsSender(context, sms)
    val mms = com.finday.app.data.mms.MmsRepository(context, prefs, sims)
    val scheduled = com.finday.app.data.schedule.ScheduledRepository(context, db, smsSender)
    val messageNotifier = MessageNotifier(context)
    val sons by lazy { com.finday.app.core.sons.SonsDiscussion(context, prefs, scope) }
    val callNotifier = CallNotifier(context)
    val enregistreur = com.finday.app.core.enregistrement.Enregistreur(context, db, prefs, contacts, scope)
    val internet = com.finday.app.unichat.Internet(context, scope)
    val arrivants = com.finday.app.unichat.ArrivantsFinday(context)
    val appels = com.finday.app.appels.GestionnaireAppels(context, internet)
    val activation = com.finday.app.unichat.ActivationAuto(context, internet, contacts, scope)
    val findayWeb = com.finday.app.sync.ServiceFinday(context, internet)
    val agent = com.finday.app.core.agent.AgentFinday(context, internet, findayWeb, scope)
    val sync = com.finday.app.sync.MoteurSync(context, internet, findayWeb, sms, calls, contacts, sims, blocks, scheduled, scope)
    val commandes = com.finday.app.sync.CommandesWeb(context, internet, findayWeb, sync, smsSender, sims, sms, blocks, calls, scheduled, scope)

    init {
        // Se déconnecter arrête la synchronisation web et en efface les copies du serveur (CDC 17),
        // l'effacement partant après coup avec le jeton de la session close.
        internet.aLaDeconnexion = { sync.arreter() }
        internet.apresDeconnexion = { autorisation -> sync.effacerApresDeconnexion(autorisation) }
        // Commande du web signalée par la connexion temps réel : exécutée sans attendre le réveil Firebase.
        internet.surCommandesWeb = { commandes.surAvis() }
        // Messagerie Internet suspendue par l'administration d'UniChat : les envois passent par SMS.
        scope.launch { findayWeb.config.collect { internet.autoriserMessagerie(it.messagerieInternet) } }
        // Session fermée pendant l'exécution : l'index et les réglages de la synchronisation appartenaient à ce compte.
        // Observé seulement après avoir vu une session, pour ne pas confondre avec un état lu avant le déverrouillage.
        scope.launch {
            var sessionVue = false
            internet.etat.collect { etat ->
                if (etat is com.finday.app.unichat.EtatCompte.Deconnecte) {
                    if (sessionVue) sync.oublierCompte()
                    sessionVue = false
                } else if (etat !is com.finday.app.unichat.EtatCompte.CodeEnvoye) {
                    sessionVue = true
                }
            }
        }
    }
}

class FindayApp : Application() {

    lateinit var container: AppContainer
        private set

    // Notifications et canaux suivent la langue choisie dans Finday, y compris
    // avant Android 13 où le système ne gère pas la langue par application (CDC 15).
    // Avant le premier déverrouillage (réception d'un SMS après redémarrage,
    // CDC 19), le stockage de l'application est inaccessible : lire la langue
    // choisie ferait planter le démarrage. La langue du système sert alors.
    override fun attachBaseContext(base: Context) {
        val deverrouille = base.getSystemService(android.os.UserManager::class.java)?.isUserUnlocked != false
        super.attachBaseContext(if (deverrouille) com.finday.app.core.system.Language.wrap(base) else base)
    }

    override fun onCreate() {
        super.onCreate()
        // Journal.init lit et écrit dans filesDir, indisponible avant le premier
        // déverrouillage ; ses écritures sont protégées par runCatching.
        Journal.init(this)
        // Rapports de plantage facultatifs (FINDAY.md 11) : le fichier est écrit ici, l'envoi dépend du réglage.
        runCatching { com.finday.app.core.crash.Plantages.installer(this) }
        container = AppContainer(this)
        createChannels()
        publishShortcuts()
        planifierTravaux()
        attendreDeverrouillage()
    }

    /**
     * Processus lancé avant le premier déverrouillage (CDC 19) : le coffre et les préférences
     * sont illisibles, planifierTravaux n'a rien fait. Au déverrouillage on reprend tout, sans
     * quoi cette instance resterait sourde (jeton Firebase jamais réinscrit) jusqu'au prochain lancement.
     */
    private fun attendreDeverrouillage() {
        val um = getSystemService(android.os.UserManager::class.java)
        if (um == null || um.isUserUnlocked) return
        val recepteur = object : android.content.BroadcastReceiver() {
            override fun onReceive(contexte: Context, intent: Intent) {
                runCatching { unregisterReceiver(this) }
                Journal.event("internet_deverrouillage", "")
                runCatching { container.internet.reprendre() }
                // Android refuse les raccourcis tant que l'utilisateur est verrouillé : la
                // publication du démarrage a échoué en silence, on la refait maintenant.
                publishShortcuts()
                planifierTravaux()
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            this, recepteur, android.content.IntentFilter(Intent.ACTION_USER_UNLOCKED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    /**
     * Travaux périodiques (mise à jour facultative, sauvegarde automatique…),
     * replanifiés à chaque démarrage selon les réglages. WorkManager vit dans
     * le stockage chiffré : rien avant le premier déverrouillage (CDC 19).
     */
    private fun planifierTravaux() {
        val um = getSystemService(android.os.UserManager::class.java)
        if (um != null && !um.isUserUnlocked) return
        container.scope.launch {
            runCatching { com.finday.app.core.update.Updates.scheduleFromSettings(this@FindayApp) }
            runCatching { com.finday.app.core.update.Updates.nettoyer(this@FindayApp) }
            runCatching { com.finday.app.core.crash.Plantages.traiterAuLancement(this@FindayApp, container.prefs) }
            runCatching { com.finday.app.data.backup.AutoBackupWorker.scheduleFromSettings(this@FindayApp) }
            runCatching { com.finday.app.data.restauration.SauvegardeEnLigneWorker.planifierAuDemarrage(this@FindayApp) }
            runCatching { com.finday.app.data.birthdays.BirthdayWorker.schedule(this@FindayApp) }
            runCatching { com.finday.app.data.cleanup.MessageCleanup.reschedule(this@FindayApp) }
            // L'agent et la synchronisation web se planifient eux-mêmes, seulement une fois le compte connecté (batterie).
        }
        // Agent Finday : son premier message (bienvenue) arrive dès la connexion au compte.
        container.scope.launch {
            container.internet.etat
                .map { it is com.finday.app.unichat.EtatCompte.Connecte }
                .distinctUntilChanged()
                .collect { connecte ->
                    // Relève de secours de l'agent : sans compte connecté, elle n'a rien à lire et ne doit pas réveiller le téléphone.
                    if (connecte) {
                        runCatching { com.finday.app.core.agent.AgentFinday.planifier(this@FindayApp) }
                    } else {
                        runCatching { com.finday.app.core.agent.AgentFinday.annuler(this@FindayApp) }
                    }
                    if (connecte) {
                        // Rapport d'appareil et configuration d'abord : l'agent y lit la version minimale requise.
                        runCatching { container.findayWeb.actualiser() }
                        runCatching { container.agent.actualiser() }
                    }
                }
        }
        // Jeton Firebase : le serveur le rattache à la SESSION et l'efface quand elle change. Il est donc
        // réinscrit dès qu'une session est ouverte, y compris quand l'état était déjà connecté au lancement
        // du processus (le flux émet sa valeur courante) et pendant les étapes de nom ou de numéro.
        container.scope.launch {
            container.internet.etat
                .map { it !is com.finday.app.unichat.EtatCompte.Deconnecte && it !is com.finday.app.unichat.EtatCompte.CodeEnvoye }
                .distinctUntilChanged()
                .collectLatest { ouverte -> if (ouverte) runCatching { container.internet.garantirJeton() } }
        }
        container.sync.demarrer()
        // Messagerie Internet : quels correspondants utilisent Finday ou UniChat. Le
        // répertoire ne suffit pas : on écrit souvent par SMS à des numéros jamais
        // enregistrés, et c'est justement avec eux que l'Internet remplace un forfait
        // SMS épuisé. Le cache de la façade limite les appels au serveur.
        // Rien n'est observé sans compte connecté : le fournisseur SMS n'est alors pas surveillé
        // pour rien pendant les réveils de Firebase ou d'un SMS reçu (CDC 19). Connecté, seules
        // les adresses des conversations sont relues, pas leur chargement complet, et les rafales
        // (plusieurs SMS, synchronisation du répertoire) sont regroupées avant de comparer.
        val numerosConnus = MutableStateFlow<Set<String>>(emptySet())
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlinx.coroutines.FlowPreview::class)
        val numerosADecouvrir = container.internet.etat
            .map { it is com.finday.app.unichat.EtatCompte.Connecte }
            .distinctUntilChanged()
            .flatMapLatest { connecte ->
                if (!connecte) {
                    kotlinx.coroutines.flow.flowOf<Set<String>?>(null)
                } else {
                    kotlinx.coroutines.flow.combine(
                        container.contacts.contacts,
                        container.sms.adressesIndividuelles,
                    ) { contacts, adresses ->
                        val duRepertoire = contacts.orEmpty().flatMap { contact -> contact.phones.map { it.number } }
                        (duRepertoire + adresses.orEmpty()).toSet()
                    }.debounce(1_000)
                }
            }
        container.scope.launch {
            numerosADecouvrir.distinctUntilChanged().collect { numeros ->
                numerosConnus.value = numeros.orEmpty()
                if (!numeros.isNullOrEmpty()) {
                    val trouves = runCatching { container.internet.decouvrir(numeros) }.getOrNull()
                    // Nouveaux arrivants : le premier résultat sert de point de départ, sans annonce.
                    // Répertoire pas encore lu : sa liste vide ferait passer ses contacts pour des nouveaux plus tard.
                    if (trouves != null && container.contacts.contacts.value != null) {
                        runCatching { container.arrivants.traiter(trouves.values, container.contacts.index.value) }
                    }
                }
            }
        }
        // Un compte qui écrit sans être reconnu : il a sans doute activé la messagerie
        // Internet après notre dernière recherche. Sans nouvelle recherche, ses messages
        // ne trouveraient pas leur conversation. Au plus une fois par demi-heure.
        container.scope.launch {
            var derniere = 0L
            kotlinx.coroutines.flow.combine(container.internet.conversations(), container.internet.contactsInternet) { conversations, connus ->
                val ids = connus.values.map { it.utilisateurId }.toSet()
                conversations.any { it.utilisateurId !in ids }
            }.distinctUntilChanged().collect { inconnu ->
                val maintenant = System.currentTimeMillis()
                if (inconnu && maintenant - derniere > 30 * 60_000L && numerosConnus.value.isNotEmpty()) {
                    derniere = maintenant
                    runCatching { container.internet.decouvrir(numerosConnus.value, forcer = true) }
                }
            }
        }
    }

    /**
     * Canaux séparés (CDC 13) : l'utilisateur règle son, vibration et
     * priorité de chacun dans Android, indépendamment des autres.
     */
    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val sonMessage = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val attributsMessage = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val canaux = listOf(
            NotificationChannel(Channels.MESSAGES, getString(R.string.channel_messages), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(sonMessage, attributsMessage)
                enableVibration(true)
            },
            NotificationChannel(Channels.CODES, getString(R.string.channel_codes), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(sonMessage, attributsMessage)
                // Un code n'a pas à apparaître en clair sur l'écran verrouillé.
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            },
            NotificationChannel(Channels.MISSED_CALLS, getString(R.string.channel_missed_calls), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(Channels.INCOMING_CALLS, getString(R.string.channel_incoming_calls), NotificationManager.IMPORTANCE_HIGH).apply {
                // La sonnerie est jouée par l'interface d'appel, pas par la notification.
                setSound(null, null)
                enableVibration(false)
            },
            NotificationChannel(Channels.ONGOING_CALLS, getString(R.string.channel_ongoing_calls), NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null)
            },
            NotificationChannel(Channels.SENDING, getString(R.string.channel_sending), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(Channels.BACKUP, getString(R.string.channel_backup), NotificationManager.IMPORTANCE_LOW),
            // Ces canaux n'étaient créés qu'à leur premier usage : jusque-là, leur page dans les
            // réglages d'Android s'ouvrait vide. Même importance qu'à leur création d'origine,
            // que les fichiers concernés gardent en secours.
            NotificationChannel(Channels.BIRTHDAYS, getString(R.string.contact_birthday_channel), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(Channels.NEW_ON_FINDAY, getString(R.string.joignables_channel), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(Channels.WEB_SENT, getString(R.string.web_sent_channel), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(Channels.AGENT, getString(R.string.agent_channel), NotificationManager.IMPORTANCE_DEFAULT),
        ) + listOfNotNull(
            // Canaux sans objet selon la variante ou la version d'Android : ne pas afficher un réglage
            // qui ne servirait jamais (CDC 22).
            NotificationChannel(Channels.UPDATES, getString(R.string.set_update_channel), NotificationManager.IMPORTANCE_LOW)
                .takeIf { Channels.updatesAvailable },
            NotificationChannel(Channels.WEB_SYNC, getString(R.string.sync_channel), NotificationManager.IMPORTANCE_MIN)
                .takeIf { Channels.webSyncVisible },
        )
        nm.createNotificationChannels(canaux)
    }

    /** Raccourcis de l'icône (CDC 3 : actions rapides). */
    private fun publishShortcuts() {
        fun raccourci(id: String, label: Int, action: String, icon: Int) =
            ShortcutInfoCompat.Builder(this, id)
                .setShortLabel(getString(label))
                .setIcon(IconCompat.createWithResource(this, icon))
                .setIntent(Intent(this, MainActivity::class.java).setAction(action))
                .build()
        runCatching {
            ShortcutManagerCompat.setDynamicShortcuts(
                this,
                listOf(
                    raccourci("ecrire", R.string.shortcut_compose, MainActivity.ACTION_COMPOSE, R.drawable.ic_shortcut_message),
                    raccourci("clavier", R.string.shortcut_dial, MainActivity.ACTION_DIALPAD, R.drawable.ic_shortcut_dialpad),
                    raccourci("contact", R.string.shortcut_contact, MainActivity.ACTION_NEW_CONTACT, R.drawable.ic_shortcut_contact),
                ),
            )
        }
    }
}

object Channels {
    const val MESSAGES = "messages"
    const val CODES = "codes"
    const val MISSED_CALLS = "appels_manques"
    const val INCOMING_CALLS = "appels_entrants"
    const val ONGOING_CALLS = "appels_en_cours"
    const val SENDING = "envoi"
    const val BACKUP = "sauvegarde"
    // Identifiants repris tels quels des fichiers qui créaient ces canaux à leur premier
    // usage : Android garde les réglages de l'utilisateur par identifiant.
    const val BIRTHDAYS = "anniversaires"
    const val UPDATES = "mises_a_jour"
    const val NEW_ON_FINDAY = "nouveaux_sur_finday"
    const val WEB_SENT = "envois_web"
    const val WEB_SYNC = "synchro_web"
    const val AGENT = "agent_finday"

    /** Mises à jour intégrées : seule la variante « direct » les propose (Distribution). */
    val updatesAvailable: Boolean get() = BuildConfig.MISE_A_JOUR_INTEGREE

    /**
     * Synchronisation web en service de premier plan : seulement avant Android 12, où un
     * travail « expedited » doit montrer une notification (MoteurSync.getForegroundInfo).
     */
    val webSyncVisible: Boolean get() = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S
}

/**
 * Tous les identifiants de notification de Finday, en un seul endroit. Deux fonctions qui
 * partagent un identifiant se remplacent l'une l'autre sans prévenir : une mise à jour
 * disponible effaçait l'avis d'un appel Internet en cours, l'agent celui de l'enregistrement,
 * et la notification d'un service de premier plan remplacée laisse le service sans avis.
 * Aucun fichier ne doit plus écrire un identifiant en dur : il ajoute une constante ici, ou
 * une plage disjointe des autres (vérifié par NotificationIdsTest).
 *
 * Plages, bornes incluses :
 * - 1 à 999 : identifiants fixes ci-dessous ;
 * - 1 000 à 1 999 : SMS envoyés sur commande de Finday web, un avis par envoi ;
 * - 10 000 à 1 009 999 : une notification par conversation SMS ;
 * - 1 100 000 à 1 199 999 : anniversaires, une par contact ;
 * - 1 200 000 à 1 209 999 : rappels « Me rappeler de rappeler » ;
 * - 2 000 000 à 2 999 999 : une notification par discussion Internet (appels manqués compris) ;
 * - 3 000 000 à 3 065 535 : correspondants du répertoire arrivés sur Finday.
 *
 * Les plages des conversations SMS et des discussions Internet gardent leurs anciennes
 * formules : une notification affichée avant la mise à jour de Finday s'efface encore à la
 * lecture. Les autres ont été déplacées parce qu'elles tombaient dans celle des conversations.
 */
object NotificationIds {
    const val MISSED_CALLS = 2
    const val INCOMING_CALL = 3
    const val ONGOING_CALL = 4
    const val BACKUP = 5
    const val SEND_FAILED = 6
    const val USSD = 7
    const val INTERNET_CALL = 8
    const val RECORDING = 9
    const val UPDATE_AVAILABLE = 11
    const val MMS_FAILED = 12
    const val AGENT = 13
    const val LOCKED_RECEPTION = 14
    /** Synchronisation web lancée en service de premier plan (travail « expedited » avant Android 12). */
    const val WEB_SYNC = 15
    const val INTERNET_TEST = 16
    const val CALL_REFUSED = 41

    /** Les identifiants fixes, pour vérifier qu'ils restent distincts et dans leur plage. */
    val FIXED: List<Int> = listOf(
        MISSED_CALLS, INCOMING_CALL, ONGOING_CALL, BACKUP, SEND_FAILED, USSD, INTERNET_CALL, RECORDING,
        UPDATE_AVAILABLE, MMS_FAILED, AGENT, LOCKED_RECEPTION, WEB_SYNC, INTERNET_TEST, CALL_REFUSED,
    )

    val FIXED_RANGE = 1..999
    val WEB_COMMANDS = 1_000..1_999
    val CONVERSATIONS = 10_000..1_009_999
    val BIRTHDAYS = 1_100_000..1_199_999
    val CALL_REMINDERS = 1_200_000..1_209_999
    val INTERNET_DISCUSSIONS = 2_000_000..2_999_999
    val NEW_ON_FINDAY = 3_000_000..3_065_535

    /** Toutes les plages, pour vérifier qu'elles ne se chevauchent pas. */
    val RANGES: List<IntRange> = listOf(
        FIXED_RANGE, WEB_COMMANDS, CONVERSATIONS, BIRTHDAYS, CALL_REMINDERS, INTERNET_DISCUSSIONS, NEW_ON_FINDAY,
    )

    // floorMod plutôt que % : une valeur négative (identifiant inattendu du fournisseur,
    // horloge) donnerait sinon un reste négatif, sorti de sa plage.

    /** Une notification par conversation. Même formule qu'avant pour un fil positif. */
    fun conversation(threadId: Long): Int = CONVERSATIONS.first + Math.floorMod(threadId, 1_000_000L).toInt()

    /** Un avis par SMS envoyé depuis le web : plusieurs envois restent tous visibles. */
    fun webCommand(instant: Long): Int = WEB_COMMANDS.first + Math.floorMod(instant, 1_000L).toInt()

    fun birthday(contactId: Long): Int = BIRTHDAYS.first + Math.floorMod(contactId, 100_000L).toInt()

    fun callReminder(id: Long): Int = CALL_REMINDERS.first + Math.floorMod(id, 10_000L).toInt()

    /**
     * Stable par discussion : les messages suivants remplacent la notification précédente.
     * La formule (valeur absolue du reste) est celle d'avant la centralisation, gardée telle
     * quelle pour retrouver les notifications déjà affichées.
     */
    fun internetDiscussion(cle: String): Int = INTERNET_DISCUSSIONS.first + kotlin.math.abs(cle.hashCode() % 1_000_000)

    fun newOnFinday(utilisateurId: String): Int = NEW_ON_FINDAY.first + (utilisateurId.hashCode() and 0xFFFF)
}

val Context.app: AppContainer get() = (applicationContext as FindayApp).container
