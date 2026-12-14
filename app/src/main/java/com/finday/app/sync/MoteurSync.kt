package com.finday.app.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.UserManager
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import androidx.work.OutOfQuotaPolicy
import androidx.work.workDataOf
import com.finday.app.R
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.core.util.changes
import com.finday.app.data.calls.CallLogRepository
import com.finday.app.data.calls.CallType
import com.finday.app.data.contacts.ContactsRepository
import com.finday.app.data.sim.SimRepository
import com.finday.app.core.system.Perms
import com.finday.app.data.sms.Box
import com.finday.app.data.sms.Delivery
import com.finday.app.data.sms.Message
import com.finday.app.data.sms.SmsRepository
import com.finday.app.unichat.EtatCompte
import com.finday.app.unichat.Internet
import com.finday.app.unichat.chiffrement.sceller
import com.finday.app.unichat.chiffrement.texteVersOctets
import com.finday.app.unichat.chiffrement.versBase64
import com.finday.app.unichat.donnees.DepotBloc
import com.finday.app.unichat.donnees.ErreurServeur
import com.finday.app.unichat.donnees.EtatChiffrement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.TimeUnit

/** Ce que l'utilisateur voit de la synchronisation web, dans l'ordre où les causes se vérifient. */
enum class EtatSync {
    /** Réglage désactivé : rien ne part du téléphone. */
    INACTIVE,

    /** L'administration d'UniChat a coupé la synchronisation. */
    SUSPENDUE,

    /** Le serveur a refusé un dépôt : 3 000 blocs ou 20 Mio atteints pour ce compte. */
    QUOTA,

    /** Cet appareil n'a pas encore l'identité du compte : il ne peut pas chiffrer. */
    ATTENTE_CLES,
    EN_COURS,
    A_JOUR,
    ERREUR,
}

/** [reste] : blocs encore à envoyer ; [envoyes] : blocs déposés ou retirés pendant cette passe. */
class ResultatPasse(val reste: Int, val envoyes: Int) {
    companion object {
        val VIDE = ResultatPasse(0, 0)
    }
}

private enum class Phase { RIEN, EN_COURS, A_JOUR, ERREUR }

/** Arrête la passe en cours sans la compter pour réussie ; la phase dit ce qu'il faut montrer. */
private class ArretPasse(val phase: Phase) : Exception()

/**
 * Synchronisation chiffrée des SMS, des appels et des noms de contacts vers
 * UniChat web (FINDAY.md sections 1 à 3). Le serveur ne voit que des blocs scellés par
 * une clé tirée de l'identité du compte : il ne lit jamais un message, un
 * numéro ni un nom (CDC 17).
 *
 * Parti pris de l'offre gratuite (D1 : 100 000 écritures par jour pour tout
 * le service) : un bloc n'est réécrit que si son contenu clair a changé
 * (empreinte gardée ici), l'envoi initial est étalé en passes de 300 blocs
 * au plus, les plus récents d'abord, et les blocs disparus sont retirés.
 *
 * Une synchronisation n'a lieu que si le compte est connecté, le chiffrement
 * prêt, le réglage actif et la synchronisation non coupée par l'administration.
 */
class MoteurSync(
    private val context: Context,
    private val internet: Internet,
    private val service: ServiceFinday,
    private val sms: SmsRepository,
    private val calls: CallLogRepository,
    private val contacts: ContactsRepository,
    private val sims: SimRepository,
    private val scope: CoroutineScope,
) {
    private val verrou = Mutex()
    private val fichierIndex = File(context.filesDir, "finday_sync_index.json")
    private val lecteurPhotos = LecteurPhotos(context)
    private val json = Json { ignoreUnknownKeys = true }

    /** Empreinte du contenu clair de chaque bloc déjà déposé, par « type/bloc ». */
    private var index: MutableMap<String, String>? = null

    private val _phase = MutableStateFlow(Phase.RIEN)

    /** État à montrer à l'utilisateur, déduit en direct des réglages, de la configuration et de la dernière passe. */
    val etat: Flow<EtatSync> = combine(
        service.syncActive,
        service.config,
        service.quotaLe,
        internet.chiffrement,
        _phase,
    ) { actif, config, quota, chiffrement, phase ->
        when {
            !actif -> EtatSync.INACTIVE
            !config.syncWeb -> EtatSync.SUSPENDUE
            quota != 0L && System.currentTimeMillis() - quota < JOUR -> EtatSync.QUOTA
            chiffrement != EtatChiffrement.PRET -> EtatSync.ATTENTE_CLES
            phase == Phase.ERREUR -> EtatSync.ERREUR
            phase == Phase.EN_COURS -> EtatSync.EN_COURS
            phase == Phase.A_JOUR -> EtatSync.A_JOUR
            else -> EtatSync.EN_COURS
        }
    }.distinctUntilChanged()

    @Volatile
    private var suiteProgrammee = false

    // --- Déclenchement -----------------------------------------------------------------------

    /**
     * Observe les fournisseurs SMS, appels et contacts tant que l'application
     * tourne et que la synchronisation est possible. Les changements sont
     * regroupés sur environ 30 s : une rafale de SMS ou une synchronisation
     * de contacts ne doit pas produire dix passes.
     */
    @OptIn(FlowPreview::class)
    fun demarrer() {
        scope.launch {
            combine(
                service.syncActive,
                internet.etat.map { it is EtatCompte.Connecte },
                internet.chiffrement,
                service.config.map { it.syncWeb },
            ) { actif, connecte, chiffrement, autorise -> actif && connecte && chiffrement == EtatChiffrement.PRET && autorise }
                .distinctUntilChanged()
                .collectLatest { possible ->
                    if (!possible) return@collectLatest
                    context.contentResolver
                        .changes(
                            Telephony.MmsSms.CONTENT_URI,
                            Telephony.Sms.CONTENT_URI,
                            CallLog.Calls.CONTENT_URI,
                            ContactsContract.Contacts.CONTENT_URI,
                        )
                        .debounce(REGROUPEMENT)
                        .conflate()
                        .collect {
                            val r = passer()
                            if (r.reste > 0 && r.envoyes > 0) demander(DELAI_SUITE)
                            // Les changements arrivés pendant cette pause se regroupent en une seule passe : sans elle,
                            // un fil d'appels ou de contacts synchronisés par Google rallumerait la radio à chaque rafale.
                            delay(PAUSE_ENTRE_PASSES)
                        }
                }
        }
        // Le travail périodique n'existe que si la synchronisation est possible : sinon il réveillerait
        // le téléphone toutes les six heures pour ne rien faire. Un effacement resté en attente a aussi besoin de lui.
        scope.launch {
            combine(service.syncActive, internet.etat.map { it is EtatCompte.Connecte }) { actif, connecte -> actif && connecte }
                .distinctUntilChanged()
                .collect { actif -> if (actif || service.effacementEnAttente) planifier(context) else annuler(context) }
        }
    }

    /** Une passe dans [delai] ms, sans en empiler : après une commande exécutée, ou pour poursuivre un envoi initial. */
    fun demander(delai: Long = 0L) {
        if (suiteProgrammee) return
        suiteProgrammee = true
        scope.launch {
            delay(delai)
            suiteProgrammee = false
            val r = runCatching { passer() }.getOrDefault(ResultatPasse.VIDE)
            if (r.reste > 0 && r.envoyes > 0) demander(DELAI_SUITE)
        }
    }

    // --- Réglage ---------------------------------------------------------------------------

    /** Le consentement a été donné : le réglage s'active, le serveur en est informé et la première passe part. */
    fun activer() {
        service.noterQuota(0L)
        service.definirSyncActive(true)
        scope.launch { runCatching { service.actualiser(forcer = true) } }
        demander(0L)
    }

    /**
     * Désactiver, c'est effacer (CDC 17) : le réglage s'éteint, puis les copies
     * du serveur sont supprimées. Faux si le serveur n'a pas pu être joint :
     * l'effacement reste à faire et sera repris dès que possible.
     */
    suspend fun desactiver(): Boolean {
        service.definirSyncActive(false)
        // Une passe en cours s'arrête d'elle-même au prochain bloc (le réglage est relu) ; on attend sa fin.
        val effacees = verrou.withLock { effacerServeur() }
        scope.launch { runCatching { service.actualiser(forcer = true) } }
        return effacees
    }

    /** Déconnexion : le réglage s'éteint sans attendre le réseau ; une passe en cours s'arrête au prochain bloc. */
    fun arreter() {
        service.definirSyncActive(false)
    }

    /**
     * Suite de la déconnexion : les copies du serveur sont effacées avec le jeton de la
     * session close. Un échec n'est pas reporté à plus tard : la prochaine session peut
     * être celle d'un autre compte, dont les copies ne doivent pas être touchées.
     */
    suspend fun effacerApresDeconnexion(autorisation: String) {
        verrou.withLock {
            val r = internet.apiDirecte { findayEffacerAvec(autorisation) }
            if (r.isSuccess) {
                service.effacementEnAttente = false
                service.noterQuota(0L)
            } else {
                Journal.event("sync_web", "effacement a la deconnexion : ${r.exceptionOrNull()?.javaClass?.simpleName}")
            }
            if (!internet.connecte()) annuler(context)
        }
    }

    /** Session fermée sans retour possible vers le serveur : tout ce qui est local au compte est oublié. */
    fun oublierCompte() {
        service.oublierCompte()
        index = null
        runCatching { fichierIndex.delete() }
        _phase.value = Phase.RIEN
    }

    private suspend fun effacerServeur(): Boolean {
        if (!internet.connecte()) {
            reinitialiserIndex()
            return true
        }
        val r = internet.api { findayEffacer() }
        return if (r.isSuccess) {
            service.effacementEnAttente = false
            service.noterQuota(0L)
            reinitialiserIndex()
            // Plus rien à reprendre : le travail périodique n'a plus de raison de réveiller le téléphone.
            if (!service.syncActive.value) annuler(context)
            true
        } else {
            service.effacementEnAttente = true
            // Hors connexion : c'est le travail périodique qui reprendra l'effacement.
            planifier(context)
            Journal.event("sync_web", "effacement : ${r.exceptionOrNull()?.javaClass?.simpleName}")
            false
        }
    }

    /** Index vide mais présent : le serveur est vide aussi, aucun rapprochement n'est à faire. */
    private fun reinitialiserIndex() {
        index = HashMap()
        ecrireIndex()
        _phase.value = Phase.RIEN
    }

    // --- Passe -----------------------------------------------------------------------------

    suspend fun passer(): ResultatPasse = verrou.withLock {
        try {
            passerInterne()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ArretPasse) {
            _phase.value = e.phase
            ResultatPasse.VIDE
        } catch (e: Exception) {
            Journal.event("sync_web", e.javaClass.simpleName)
            _phase.value = Phase.ERREUR
            ResultatPasse.VIDE
        }
    }

    private fun deverrouille(): Boolean {
        val um = context.getSystemService(UserManager::class.java)
        return um == null || um.isUserUnlocked
    }

    private suspend fun passerInterne(): ResultatPasse {
        if (!deverrouille()) return ResultatPasse.VIDE
        service.recharger()
        // Un effacement qui avait échoué faute de réseau passe avant tout, même réglage éteint.
        if (service.effacementEnAttente && internet.connecte()) effacerServeur()
        if (!service.syncActive.value || !internet.connecte()) return ResultatPasse.VIDE
        if (service.quotaRecent()) return ResultatPasse.VIDE
        service.actualiserConfigSiVieille()
        if (!service.config.value.syncWeb) return ResultatPasse.VIDE
        val cle = internet.cleSynchronisation() ?: return ResultatPasse.VIDE

        _phase.value = Phase.EN_COURS
        val lecture = lire(FormatBlocs.cleConversation(cle))
        val souhaits = lecture.blocs.associateBy { it.cle }
        val empreintes = souhaits.mapValues { FormatBlocs.empreinte(it.value.json) }
        // Index absent : il a été perdu (réinstallation, nouvelle liaison). Le serveur a peut-être des blocs
        // que ce téléphone ne connaît plus ; il faut les retirer et tout redéposer.
        val rapprocher = !fichierIndex.exists()
        val connus = chargerIndex()

        var envoyes = 0
        try {
            if (rapprocher) {
                for (type in lecture.types) {
                    val liste = appeler { findayBlocs(type) }
                    for (m in liste.blocs) {
                        val k = "${m.type}/${m.bloc}"
                        if (k !in souhaits) retirer(m.type, m.bloc)
                    }
                }
            }

            var budget = MAX_BLOCS
            val disparus = connus.keys.filter { it.substringBefore('/') in lecture.types && it !in souhaits }
            val retires = disparus.take(budget)
            for (k in retires) {
                controlerReglage()
                retirer(k.substringBefore('/'), k.substringAfter('/'))
                connus.remove(k)
                budget--
                envoyes++
            }

            val aEnvoyer = souhaits.values
                .filter { connus[it.cle] != empreintes[it.cle] }
                .sortedByDescending { it.priorite }
            val deposes = aEnvoyer.take(budget)
            for (b in deposes) {
                controlerReglage()
                val scelle = withContext(Dispatchers.Default) {
                    versBase64(sceller(cle, texteVersOctets(b.json), texteVersOctets("Finday-sync:${b.type}:${b.bloc}")))
                }
                if (scelle.length > TAILLE_CHIFFREE_MAX) {
                    Journal.event("sync_web", "bloc trop gros")
                    continue
                }
                appeler { findayDeposer(b.type, b.bloc, DepotBloc(scelle)) }
                connus[b.cle] = empreintes.getValue(b.cle)
                envoyes++
                if (envoyes % 50 == 0) ecrireIndex()
            }
            val reste = (disparus.size - retires.size) + (aEnvoyer.size - deposes.size)
            service.noterSync(System.currentTimeMillis())
            _phase.value = if (reste > 0) Phase.EN_COURS else Phase.A_JOUR
            return ResultatPasse(reste, envoyes)
        } finally {
            ecrireIndex()
        }
    }

    /** Le réglage peut être éteint pendant une longue passe : on s'arrête avant d'écrire une copie de plus. */
    private fun controlerReglage() {
        if (!service.syncActive.value) throw ArretPasse(Phase.RIEN)
    }

    /** Un appel dont les refus connus arrêtent la passe sans la faire reboucler (413 quota, 503 coupée). */
    private suspend fun <T> appeler(bloc: suspend com.finday.app.unichat.donnees.UniChatApi.() -> T): T =
        internet.api(bloc).getOrElse { throw classer(it) }

    private suspend fun retirer(type: String, bloc: String) {
        val r = internet.api { findayRetirerBloc(type, bloc) }
        val e = r.exceptionOrNull() ?: return
        // 404 : le bloc n'existe déjà plus, c'est le but.
        if (e is ErreurServeur && e.statut == 404) return
        throw classer(e)
    }

    private fun classer(e: Throwable): Throwable = when {
        e is CancellationException -> e
        e is ErreurServeur && e.statut == 413 && e.code == "quota_finday" -> {
            service.noterQuota(System.currentTimeMillis())
            ArretPasse(Phase.RIEN)
        }
        e is ErreurServeur && e.statut == 503 && e.code == "finday_sync_coupee" -> {
            service.noterSyncCoupee()
            ArretPasse(Phase.RIEN)
        }
        else -> {
            Journal.event("sync_web", e.javaClass.simpleName)
            ArretPasse(Phase.ERREUR)
        }
    }

    // --- Lecture du téléphone -----------------------------------------------------------------

    private class Lecture(val blocs: List<BlocClair>, val types: Set<String>)

    /**
     * Ce que le téléphone contient, mis en blocs. Un type dont la permission
     * manque n'entre pas dans [Lecture.types] : ses blocs déjà déposés ne sont
     * alors pas pris pour disparus.
     */
    private suspend fun lire(cleConversation: ByteArray): Lecture = withContext(Dispatchers.IO) {
        val depuis = FormatBlocs.debutFenetre(System.currentTimeMillis())
        val blocs = ArrayList<BlocClair>()
        val types = HashSet<String>()

        if (sms.canRead()) {
            val liste = withTimeoutOrNull(DELAI_LECTURE) { sms.conversations.filterNotNull().first() }
            if (liste != null) {
                types += "sms"
                val sources = liste
                    // Les conversations privées sont cachées de la liste principale : elles ne quittent pas le téléphone.
                    .filter { !it.hidden && it.addresses.isNotEmpty() && it.date >= depuis }
                    .map { cv ->
                        val messages = sms.loadMessages(cv.threadId, MESSAGES_MAX, depuis).orEmpty().mapNotNull(::versSource)
                        ConversationSource(cv.addresses, cv.date, cv.snippet, cv.unread, messages)
                    }
                blocs += FormatBlocs.blocsSms(sources, depuis, cleConversation)
            }
        }

        if (calls.canRead()) {
            val liste = calls.query(APPELS_MAX, "${CallLog.Calls.DATE} >= ?", arrayOf(depuis.toString()))
            if (liste != null) {
                types += "appels"
                val sources = liste.mapNotNull { a ->
                    val genre = when (a.type) {
                        CallType.INCOMING -> 'r'
                        CallType.OUTGOING -> 'e'
                        CallType.MISSED -> 'm'
                        CallType.REJECTED -> 'x'
                        CallType.BLOCKED -> 'b'
                        // Messagerie vocale et types inconnus : pas dans le contrat.
                        else -> return@mapNotNull null
                    }
                    AppelSource("a${a.id}", a.number, a.date, a.durationSeconds, genre)
                }
                blocs += FormatBlocs.blocsAppels(sources, depuis)
            }
        }

        if (contacts.canRead()) {
            val liste = withTimeoutOrNull(DELAI_LECTURE) { contacts.contacts.filterNotNull().first() }
            if (liste != null) {
                types += "contacts"
                blocs += FormatBlocs.blocsContacts(liste.map { ContactSource(it.name, it.phones.map { p -> p.number }) })
                // Les vignettes suivent les contacts : même permission, même consentement.
                types += "photos"
                blocs += FormatBlocs.blocsPhotos(lecteurPhotos.lire(liste))
            }
        }

        // Sans l'autorisation de lire l'état du téléphone, la liste serait vide à tort : on ne publie rien.
        if (Perms.granted(context, Perms.PHONE_STATE)) {
            sims.refresh()
            val parDefaut = sims.defaultSmsSubscriptionId()
            types += "appareil"
            blocs += FormatBlocs.blocSims(
                sims.sims.value.map { SimSource(it.slotIndex + 1, it.carrier.ifBlank { it.label }, it.number.ifBlank { null }, it.subscriptionId == parDefaut) },
            )
        }
        Lecture(blocs, types)
    }

    private fun versSource(m: Message): MessageSource? {
        val etat = when (m.box) {
            Box.RECEIVED -> 'r'
            Box.SENT -> 'e'
            Box.SENDING -> 'a'
            Box.FAILED -> 'x'
            Box.DRAFT -> return null
        }
        val sim = sims.bySubscription(m.subscriptionId)?.slotIndex?.plus(1)
        // L'accusé de l'opérateur n'existe que pour un SMS envoyé ; sans rapport, on ne prétend rien (CDC 9).
        val statut = when {
            m.isMms || etat != 'e' -> null
            m.delivery == Delivery.DELIVERED -> 'r'
            m.delivery == Delivery.FAILED -> 'x'
            else -> null
        }
        return MessageSource((if (m.isMms) "m" else "s") + m.id, m.date, etat, m.body, m.isMms, sim, statut)
    }

    // --- Index local ---------------------------------------------------------------------------

    private fun chargerIndex(): MutableMap<String, String> {
        index?.let { return it }
        val lu = runCatching {
            if (fichierIndex.exists()) json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), fichierIndex.readText()) else null
        }.getOrNull()
        return (lu?.toMutableMap() ?: HashMap()).also { index = it }
    }

    private fun ecrireIndex() {
        val i = index ?: return
        runCatching { fichierIndex.writeText(json.encodeToString(MapSerializer(String.serializer(), String.serializer()), i)) }
    }

    companion object {
        private const val JOUR = 24 * 60 * 60 * 1000L
        private const val MAX_BLOCS = 300
        private const val TAILLE_CHIFFREE_MAX = 512 * 1024
        private const val REGROUPEMENT = 30_000L
        private const val DELAI_SUITE = 60_000L
        private const val PAUSE_ENTRE_PASSES = 120_000L
        private const val DELAI_LECTURE = 20_000L
        private const val MESSAGES_MAX = 50_000
        private const val APPELS_MAX = 20_000
        private const val TRAVAIL = "finday-sync"
        private const val TRAVAIL_SUITE = "finday-sync-suite"
        private const val TRAVAIL_RAPIDE = "finday-sync-rapide"

        /** Passe toutes les six heures, seulement avec réseau ; sans effet tant que la synchronisation n'est pas possible. */
        fun planifier(context: Context) {
            val requete = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(contraintes())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(TRAVAIL, ExistingPeriodicWorkPolicy.UPDATE, requete)
        }

        fun annuler(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(TRAVAIL)
            wm.cancelUniqueWork(TRAVAIL_SUITE)
            wm.cancelUniqueWork(TRAVAIL_RAPIDE)
        }

        /** Réseau requis, et pas de passe quand la batterie est faible : la synchronisation peut attendre. */
        private fun contraintes() = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()

        /** Instant du dernier déclenchement rapide : le travail s'en sert pour savoir si une demande est arrivée pendant sa passe. */
        @Volatile
        internal var demandeLe = 0L

        /**
         * Synchronisation rapide, à appeler quand le téléphone vient de changer
         * (SMS reçu, envoyé, remis ou échoué, appel terminé, commande du web
         * exécutée). Elle passe par WorkManager « expedited » et non par les
         * observateurs de [demarrer], qui ne vivent que tant que l'application
         * tourne : Finday fermée, le web restait sinon plusieurs heures en retard.
         *
         * Les déclenchements rapprochés se fondent en un seul : un travail
         * unique, `KEEP` pendant qu'il attend ou tourne, et il vérifie en
         * finissant si une demande est arrivée entre-temps.
         */
        fun declencher(context: Context) {
            val c = context.applicationContext
            // Rien n'est demandé au système si la synchronisation est éteinte (CDC 17 : consentement).
            if (!c.app.findayWeb.syncActive.value) return
            demandeLe = System.currentTimeMillis()
            val requete = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(workDataOf(SyncWorker.RAPIDE to true))
                // Quota épuisé : la passe part comme un travail ordinaire plutôt que d'être perdue.
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(c).enqueueUniqueWork(TRAVAIL_RAPIDE, ExistingWorkPolicy.KEEP, requete)
        }

        /** Suite d'un envoi initial trop gros pour une passe : une autre dans un quart d'heure. */
        fun planifierSuite(context: Context) {
            val requete = OneTimeWorkRequestBuilder<SyncWorker>()
                .setInitialDelay(15, TimeUnit.MINUTES)
                .setConstraints(contraintes())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(TRAVAIL_SUITE, ExistingWorkPolicy.KEEP, requete)
        }
    }
}

/** Passe périodique en arrière-plan ; sans effet si la synchronisation web n'est pas active. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sync = applicationContext.app.sync
        var r = ResultatPasse.VIDE
        if (inputData.getBoolean(RAPIDE, false)) {
            // Passes successives tant qu'une demande arrive pendant la précédente, trois au plus.
            for (i in 1..PASSES_RAPIDES_MAX) {
                // Les accusés d'envoi et de remise suivent le SMS de quelques secondes : cette attente les fond dans la même passe.
                delay(REGROUPEMENT_RAPIDE)
                val vue = MoteurSync.demandeLe
                r = runCatching { sync.passer() }.getOrDefault(ResultatPasse.VIDE)
                if (MoteurSync.demandeLe <= vue) break
            }
        } else {
            r = runCatching { sync.passer() }.getOrDefault(ResultatPasse.VIDE)
        }
        return fin(r)
    }

    private fun fin(r: ResultatPasse): Result {
        if (r.reste > 0 && r.envoyes > 0) MoteurSync.planifierSuite(applicationContext)
        return Result.success()
    }

    /** Avant Android 12, un travail « expedited » tourne comme service de premier plan et doit montrer une notification. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val c = applicationContext
        c.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CANAL, c.getString(R.string.sync_channel), NotificationManager.IMPORTANCE_MIN),
        )
        val n = NotificationCompat.Builder(c, CANAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(c.getString(R.string.sync_notif_title))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIF_ID, n)
    }

    companion object {
        const val RAPIDE = "rapide"
        private const val PASSES_RAPIDES_MAX = 3
        private const val REGROUPEMENT_RAPIDE = 6_000L
        private const val CANAL = "synchro_web"
        private const val NOTIF_ID = com.finday.app.NotificationIds.WEB_SYNC
    }
}
