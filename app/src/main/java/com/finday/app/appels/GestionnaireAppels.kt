package com.finday.app.appels

import android.content.Context
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.db.AppelInternetJournal
import com.finday.app.core.log.Journal
import com.finday.app.telecom.CallManager
import com.finday.app.unichat.Internet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/** Photographie de l'appel Internet en cours, pour l'écran d'appel et la notification. */
data class AppelInternet(
    val id: String,
    val utilisateurId: String,
    val nom: String,
    val sortant: Boolean,
    val etat: EtatAppel,
    /** Entrant seulement : la personne a accepté, la connexion s'établit. */
    val accepte: Boolean = false,
    /** Instant où la voix s'est établie, pour la durée affichée. */
    val connecteLe: Long? = null,
    val microCoupe: Boolean = false,
    /** Sortie audio utilisée, et sorties proposées (écouteur, haut-parleur, casque, Bluetooth). */
    val sortie: TypeSortie = TypeSortie.ECOUTEUR,
    val sorties: Set<TypeSortie> = emptySet(),
    /** Voix coupée, redémarrage ICE en cours : « Reconnexion… » (20 s au plus). */
    val reconnexion: Boolean = false,
    /** Cet appareil a mis l'appel en attente (appel téléphonique en cours). */
    val enAttente: Boolean = false,
    /** Le correspondant a mis l'appel en attente. */
    val attenteDistante: Boolean = false,
    /** Un autre appareil du même compte a répondu ou refusé. */
    val ailleurs: Boolean = false,
    /** Appel sortant : aucun téléphone du correspondant n'a encore sonné après quelques secondes. */
    val pasEncoreJoignable: Boolean = false,
    /** Code à six chiffres à comparer à voix haute, dérivé des deux empreintes DTLS. */
    val code: String? = null,
    /** Début de l'appel (envoi ou réception de l'offre), pour le journal. */
    val debutLe: Long = 0L,
    /** Renseignés à la fin : durée de la voix et octets échangés (null si libwebrtc n'a pas répondu). */
    val dureeSecondes: Long = 0L,
    val octetsEnvoyes: Long? = null,
    val octetsRecus: Long? = null,
)

/** Ce que devient une demande d'appel sortant. */
enum class ResultatAppel { LANCE, OCCUPE, WIFI_REQUIS }

/** Délai laissé à la connexion média une fois l'appel accepté, avant d'abandonner. */
private const val DELAI_CONNEXION_MS = 30_000L
/** L'écran d'un appel terminé reste le temps de lire son issue ; un peu plus s'il affiche durée et données. */
private const val DUREE_FIN_MS = 2_500L
private const val DUREE_FIN_CONNECTE_MS = 5_000L
/** Attente maximale des statistiques de libwebrtc à la fin de l'appel. */
private const val DELAI_STATS_MS = 1_000L
/**
 * Appel sortant : passé ce délai sans qu'aucun téléphone du correspondant ne
 * sonne, l'écran l'indique ; passé le second, l'appel s'arrête « injoignable ».
 * Le réveil par FCM prend quelques secondes : le second délai lui en laisse largement.
 */
private const val DELAI_INDICATION_MS = 8_000L
private const val DELAI_INJOIGNABLE_MS = 30_000L
/** Le signal de fin dure 2 s ; le générateur de tonalités est libéré ensuite. */
private const val DELAI_LIBERATION_TONALITE_MS = 2_500L
/** Intervalle entre deux essais d'envoi du « sonne » qui n'a pas pu partir. */
private const val DELAI_RELANCE_SONNE_MS = 2_000L
private const val CANDIDATS_MAX = 64
private const val VUS_MAX = 32

/**
 * Orchestre un appel voix à la fois : signalisation chiffrée (via
 * [Internet]), moteur WebRTC, audio, service de premier plan. Tout l'état est
 * modifié sur un seul fil logique : les messages du réseau, les boutons et les
 * rappels de libwebrtc arrivent dans le désordre et se bousculeraient sinon.
 *
 * Lot 2 : une offre de moins de 45 s sonne application ouverte ou fermée (le
 * réveil Firebase la fait lire, la notification plein écran l'annonce), et
 * l'appel est déclaré à Android par Core-Telecom ([TelecomAppel]).
 *
 * Lot 3 : reconnexion après un changement de réseau (redémarrage ICE),
 * sorties audio, journal, appareils multiples du même compte, collisions et
 * mise en attente par un appel téléphonique, code de vérification.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GestionnaireAppels(
    private val contexte: Context,
    private val internet: Internet,
) {
    private val ordre = CoroutineScope(SupervisorJob() + kotlinx.coroutines.Dispatchers.Default.limitedParallelism(1))
    private val audio = AudioAppel(contexte)
    private val verrou = Any()

    private val _appel = MutableStateFlow<AppelInternet?>(null)
    val appel: StateFlow<AppelInternet?> = _appel.asStateFlow()

    private var moteur: MoteurAudio? = null
    private var offreRecue: String? = null
    private val candidatsEntrants = mutableListOf<CandidatIce>()
    private val candidatsSortants = mutableListOf<CandidatIce>()
    private var signalisationPrete = false
    private var delai: Job? = null
    private var nettoyage: Job? = null
    private val sonnerie = SonnerieAppel(contexte)

    /** Touche de volume pendant la sonnerie : coupe sonnerie et vibration, l'appel reste affiché. */
    private val coupure = com.finday.app.core.appel.CoupureVolume(contexte) { couperSonnerie() }
    private val tonalite = TonaliteAppel()
    private var joignabilite: Job? = null

    /** Appel sortant : la réponse du correspondant est arrivée, la voix s'établit (le délai qui suit est celui de la connexion). */
    private var reponseRecue = false

    /** Envoi groupé des candidats ICE : au plus un message toutes les 300 ms. */
    private var envoiIce: Job? = null
    private var dernierEnvoiIce: Long? = null

    /** Appels déjà présentés : une resynchronisation qui rejoue une offre ne doit pas faire sonner deux fois. */
    private val vus = LinkedHashSet<String>()

    // Reconnexion (lot 3).
    private var reconnexionDepuis: Long? = null
    private var surveillance: Job? = null
    private var rappelReseau: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var reseauCourant: Network? = null
    @Volatile
    private var reseauVu = false

    // Sorties audio (lot 3).
    private var sortieManuelle = false
    private var sortiesDispo: Set<TypeSortie> = emptySet()
    private var sortieAppliquee = false

    // Appel téléphonique en cours : l'appel Internet est mis en attente (lot 3).
    private var gsmPresent = false

    private val telecom = TelecomAppel(
        contexte,
        surReponse = { accepterDepuisSysteme() },
        surFin = { raccrocher() },
        surAttente = { attente -> ordre.launch { _appel.value?.let { changerAttente(it, attente) } } },
        surSorties = { actualiserSorties() },
    )

    private val sortie = Channel<Pair<String, MessageAppel>>(Channel.UNLIMITED)
    private val recus = Channel<Triple<String, Long, MessageAppel>>(Channel.UNLIMITED)

    init {
        internet.surMessageAppel = { de, le, message -> recus.trySend(Triple(de, le, message)) }
        // Un seul consommateur : les messages sont traités l'un après l'autre. Une offre de redémarrage ICE
        // doit être posée avant les candidats qui la suivent, sans quoi ils seraient lus avec l'ancienne session.
        ordre.launch {
            for ((de, le, message) in recus) {
                try {
                    recu(de, le, message)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Journal.event("appel_internet", "message_ignore")
                }
            }
        }
        // Un seul consommateur : offre, candidats et fin partent dans l'ordre où ils ont été produits.
        ordre.launch {
            for ((utilisateur, message) in sortie) {
                val parti = internet.envoyerAppel(utilisateur, message)
                // Diagnostic sans donnée personnelle : seule la phase qui n'a pas pu partir.
                if (!parti) Journal.event("appel_internet", "envoi_echec_" + message.phase.name.lowercase())
                if (!parti && (message.phase == PhaseAppel.OFFRE || message.phase == PhaseAppel.REPONSE) && !message.relance) {
                    appliquerSi(message.appel, EvenementAppel.ECHEC)
                }
                if (parti && message.phase == PhaseAppel.OFFRE && !message.relance) offrePartie(message.appel)
                if (!parti && message.phase == PhaseAppel.SONNE) relancerSonne(utilisateur, message)
            }
        }
        // Un appel téléphonique qui arrive met l'appel Internet en attente, au lieu de le couper.
        ordre.launch { CallManager.calls.collect { liste -> surAppelGsm(liste.isNotEmpty()) } }
    }

    /** Un appel est-il en cours (ligne occupée) : Internet, ou un appel téléphonique classique. */
    fun occupe(): Boolean = _appel.value?.etat?.occupe() == true || CallManager.calls.value.isNotEmpty()

    /** Réserve la ligne : un seul appel à la fois. */
    private fun reserver(a: AppelInternet): Boolean = synchronized(verrou) {
        if (occupe()) return false
        nettoyage?.cancel()
        reconnexionDepuis = null
        reponseRecue = false
        sortieManuelle = false
        sortiesDispo = emptySet()
        sortieAppliquee = false
        _appel.value = a
        // Libérée à la fin de l'appel (terminer) : sans elle, l'offre ou la réponse ne part pas.
        internet.garderConnexionAppel()
        true
    }

    // --- Réseau ---------------------------------------------------------------------------

    private fun reseauActif(): NetworkCapabilities? {
        val cm = contexte.getSystemService(ConnectivityManager::class.java) ?: return null
        val reseau = cm.activeNetwork ?: return null
        return cm.getNetworkCapabilities(reseau)
    }

    private fun reseauDisponible(): Boolean = reseauActif() != null

    /** Wi-Fi ou Ethernet : le réglage « Appels Internet en Wi-Fi seulement » s'y appuie. */
    private fun surWifi(): Boolean {
        val c = reseauActif() ?: return false
        return c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private suspend fun wifiSeulement(): Boolean = runCatching { contexte.app.prefs.current().appelsWifiSeulement }.getOrDefault(false)

    // --- Actions de la personne ---------------------------------------------------------

    /** Lance un appel sortant. L'autorisation du micro doit déjà être accordée. */
    suspend fun appeler(utilisateurId: String, nom: String): ResultatAppel {
        if (!appelInternetPermis(wifiSeulement(), surWifi())) return ResultatAppel.WIFI_REQUIS
        val id = UUID.randomUUID().toString()
        if (!reserver(AppelInternet(id, utilisateurId, nom, sortant = true, etat = EtatAppel.SORTANT, debutLe = maintenant()))) {
            return ResultatAppel.OCCUPE
        }
        telecom.declarer(id, nom, entrant = false)
        ordre.launch {
            try {
                reinitialiserSignalisation()
                // Garde-fou si l'offre ne part jamais ; réarmé, avec le délai « injoignable », quand elle part.
                armerDelai(id, DELAI_ABSENCE_MS)
                if (!demarrerMoteur(utilisateurId, id)) return@launch
                val sdp = moteur!!.creerOffre()
                // Annulé pendant la création de l'offre : l'appel terminé garde son identifiant quelques
                // secondes à l'écran, l'offre partait quand même et faisait sonner le correspondant.
                if (!toujoursActif(id)) return@launch
                envoyer(utilisateurId, MessageAppel(id, PhaseAppel.OFFRE, maintenant(), sdp = sdp))
                signalisationOuverte(utilisateurId, id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Diagnostic sans donnée personnelle : la classe d'exception seulement.
                Journal.event("appel_internet", "echec_depart_" + e.javaClass.simpleName)
                appliquerSi(id, EvenementAppel.ECHEC)
            }
        }
        return ResultatAppel.LANCE
    }

    /** Accepte l'appel entrant (micro autorisé) : le moteur se crée alors, pas avant. */
    fun accepter() {
        ordre.launch {
            val a = _appel.value ?: return@launch
            val offre = offreRecue
            if (a.etat != EtatAppel.ENTRANT || a.accepte || offre == null) return@launch
            _appel.value = a.copy(accepte = true)
            arreterSonnerie()
            telecom.repondu()
            // Les autres appareils du compte cessent de sonner (lot 3) ; l'appelant ignore ce message.
            envoyer(a.utilisateurId, MessageAppel(a.id, PhaseAppel.PRIS, maintenant()))
            armerDelai(a.id, DELAI_CONNEXION_MS)
            try {
                reinitialiserSignalisation()
                if (!demarrerMoteur(a.utilisateurId, a.id)) return@launch
                candidatsEntrants.forEach { moteur?.ajouterCandidat(it) }
                candidatsEntrants.clear()
                val sdp = moteur!!.repondre(offre)
                if (!toujoursActif(a.id)) return@launch
                envoyer(a.utilisateurId, MessageAppel(a.id, PhaseAppel.REPONSE, maintenant(), sdp = sdp))
                signalisationOuverte(a.utilisateurId, a.id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Journal.event("appel_internet", "echec_reponse_" + e.javaClass.simpleName)
                appliquerSi(a.id, EvenementAppel.ECHEC)
            }
        }
    }

    /**
     * Réponse venue d'Android (casque Bluetooth, voiture) : sans micro autorisé
     * le moteur ne peut pas démarrer, l'écran s'ouvre alors pour le demander.
     */
    private fun accepterDepuisSysteme() {
        val micro = ContextCompat.checkSelfPermission(contexte, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micro) accepter() else ouvrirEcran(repondre = true)
    }

    fun refuser() {
        ordre.launch { _appel.value?.takeIf { it.etat == EtatAppel.ENTRANT && !it.accepte }?.let { terminer(it, EvenementAppel.REFUSER) } }
    }

    /** Raccroche, annule l'appel sortant, ou refuse l'appel entrant pas encore accepté. */
    fun raccrocher() {
        ordre.launch {
            val a = _appel.value ?: return@launch
            terminer(a, if (a.etat == EtatAppel.ENTRANT && !a.accepte) EvenementAppel.REFUSER else EvenementAppel.RACCROCHER)
        }
    }

    fun couperMicro(coupe: Boolean) {
        ordre.launch {
            // Pendant une mise en attente le micro reste coupé quoi que dise le bouton.
            moteur?.couperMicro(coupe || _appel.value?.enAttente == true)
            _appel.update { it?.copy(microCoupe = coupe) }
        }
    }

    /** Choix de la personne dans le sélecteur de sortie : il prime sur le choix automatique tant qu'il reste possible. */
    fun choisirSortie(sortie: TypeSortie) {
        ordre.launch {
            if (_appel.value == null) return@launch
            sortieManuelle = true
            appliquerSortie(sortie)
            _appel.update { it?.copy(sortie = sortie) }
        }
    }

    /** Core-Telecom route le son quand l'appel est déclaré ; sinon (ou s'il refuse) AudioManager s'en charge. */
    private suspend fun appliquerSortie(sortie: TypeSortie) {
        if (telecom.declare && telecom.choisirSortie(sortie)) return
        audio.choisir(sortie)
    }

    /** Un casque, un Bluetooth ou un câble est apparu ou a disparu : la sortie suit (lot 3). */
    fun actualiserSorties() {
        ordre.launch {
            val a = _appel.value ?: return@launch
            if (a.etat.termine) return@launch
            val dispo = (if (telecom.declare) telecom.sortiesDisponibles() else emptySet()).ifEmpty { audio.disponibles() }
            val voulue = sortieApresChangement(sortiesDispo, dispo, a.sortie.takeIf { sortieAppliquee }, sortieManuelle)
            sortiesDispo = dispo
            if (!sortieAppliquee || voulue != a.sortie) {
                sortieAppliquee = true
                appliquerSortie(voulue)
            }
            _appel.update { if (it?.id == a.id) it.copy(sortie = voulue, sorties = dispo) else it }
        }
    }

    // --- Mise en attente par un appel téléphonique -------------------------------------------------

    private fun surAppelGsm(present: Boolean) {
        gsmPresent = present
        val a = _appel.value ?: return
        val etabli = a.etat == EtatAppel.EN_COURS && a.connecteLe != null
        if (doitMettreEnAttente(present, etabli, a.enAttente)) changerAttente(a, true)
        else if (doitReprendre(present, a.enAttente)) changerAttente(a, false)
    }

    /** Micro coupé et correspondant prévenu (« attente »), ou l'inverse à la reprise. Sans effet si l'état est déjà celui-là. */
    private fun changerAttente(a: AppelInternet, attente: Boolean) {
        val courant = _appel.value?.takeIf { it.id == a.id } ?: return
        if (courant.enAttente == attente || courant.etat != EtatAppel.EN_COURS) return
        moteur?.couperMicro(attente || courant.microCoupe)
        if (!attente) {
            // L'appel téléphonique a pu changer le mode audio : on le remet, puis la sortie choisie.
            audio.reprendre()
            sortieAppliquee = false
            actualiserSorties()
        }
        telecom.attente(attente)
        envoyer(a.utilisateurId, MessageAppel(a.id, if (attente) PhaseAppel.ATTENTE else PhaseAppel.REPRISE, maintenant()))
        _appel.update { it?.copy(enAttente = attente) }
    }

    // --- Messages reçus -------------------------------------------------------------------

    private suspend fun recu(de: String, le: Long, m: MessageAppel) {
        val actuel = _appel.value
        val moi = internet.monId()
        // Un autre de mes appareils a répondu ou refusé : celui-ci cesse de sonner (seule phase venue de mon propre compte).
        if (m.phase == PhaseAppel.PRIS) {
            if (moi != null && de == moi) priAilleurs(m.appel)
            return
        }
        if (m.phase == PhaseAppel.OFFRE) {
            if (m.relance) {
                relanceRecue(de, m)
                return
            }
            // Offre déjà présentée, ou celle de l'appel en cours : rien à faire.
            if (actuel?.id == m.appel || m.appel in vus) return
            // Offre trop ancienne, découverte à la reconnexion ou par le réveil : appel manqué, sans sonnerie.
            if (offreExpiree(le, maintenant())) {
                memoriserVu(m.appel)
                manqueSansSonnerie(m.appel, de, le)
                return
            }
            // Deux personnes qui s'appellent en même temps : le plus petit identifiant garde son appel sortant.
            val decision = decisionCollision(
                monId = moi,
                correspondant = de,
                sortantEnAttente = actuel != null && actuel.sortant && (actuel.etat == EtatAppel.SORTANT || actuel.etat == EtatAppel.SONNE),
                appelCourant = actuel?.id,
                appelOffert = m.appel,
                memeCorrespondantQueLappelCourant = actuel?.utilisateurId == de,
            )
            if (decision == DecisionCollision.GARDER_SORTANT) {
                memoriserVu(m.appel)
                return
            }
            memoriserVu(m.appel)
            if (decision == DecisionCollision.BASCULER_ENTRANT && actuel != null) abandonnerSansTrace(actuel)
            val nom = nomDe(de)
            val a = AppelInternet(m.appel, de, nom, sortant = false, etat = EtatAppel.ENTRANT, debutLe = le)
            if (!permisEnEntrant()) {
                // Réglage « Wi-Fi seulement » hors Wi-Fi : l'appelant est prévenu, la personne voit un appel manqué.
                envoyer(de, MessageAppel(m.appel, PhaseAppel.OCCUPE, maintenant()))
                enregistrerManque(a)
                return
            }
            if (!reserver(a)) {
                envoyer(de, MessageAppel(m.appel, PhaseAppel.OCCUPE, maintenant()))
                enregistrerManque(a)
                return
            }
            offreRecue = m.sdp
            candidatsEntrants.clear()
            armerDelai(m.appel, sonnerieRestanteMs(le, maintenant()))
            telecom.declarer(m.appel, nom, entrant = true)
            if (decision == DecisionCollision.BASCULER_ENTRANT && micro()) {
                // Les deux personnes voulaient parler : l'appel du correspondant est accepté sans sonner.
                ServiceAppel.demarrer(contexte)
                if (internet.auPremierPlan) ouvrirEcran()
                accepter()
                return
            }
            envoyer(de, MessageAppel(m.appel, PhaseAppel.SONNE, maintenant()))
            // La notification plein écran (service de premier plan) annonce l'appel quand Finday n'est pas visible.
            ServiceAppel.demarrer(contexte)
            sonnerie.demarrer()
            coupure.armer()
            if (internet.auPremierPlan) ouvrirEcran()
            return
        }
        // Tout le reste ne vaut que pour l'appel en cours, et de la part de son correspondant.
        if (actuel == null || actuel.id != m.appel || actuel.utilisateurId != de) return
        when (m.phase) {
            PhaseAppel.SONNE -> {
                Journal.event("appel_internet", "sonnerie_distante")
                appliquer(actuel, EvenementAppel.SONNERIE_DISTANTE)
            }
            PhaseAppel.REPONSE -> {
                val mo = moteur
                if (actuel.sortant && actuel.connecteLe == null && mo != null && mo.offreLocaleEnAttente) {
                    // Le correspondant a répondu : il est joignable, même si son « sonne » s'est perdu.
                    // Sans cela, une voix lente à s'établir finissait en « injoignable » à 30 s.
                    joignabilite?.cancel()
                    reponseRecue = true
                    armerDelai(actuel.id, DELAI_CONNEXION_MS)
                    _appel.update { if (it?.id == actuel.id) it.copy(pasEncoreJoignable = false) else it }
                }
                if (mo != null && mo.offreLocaleEnAttente) {
                    try {
                        mo.poserReponse(m.sdp ?: return)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Une renégociation ratée ne tue pas la voix qui passe encore ; la surveillance réessaiera.
                        if (actuel.connecteLe == null) appliquer(actuel, EvenementAppel.ECHEC)
                    }
                }
            }
            PhaseAppel.ICE -> for (c in m.candidats) {
                val m2 = moteur
                if (m2 != null) m2.ajouterCandidat(c) else if (candidatsEntrants.size < CANDIDATS_MAX) candidatsEntrants += c
            }
            PhaseAppel.REFUS -> appliquer(actuel, EvenementAppel.REFUS_DISTANT)
            PhaseAppel.OCCUPE -> appliquer(actuel, EvenementAppel.OCCUPE_DISTANT)
            PhaseAppel.FIN, PhaseAppel.ANNULE -> appliquer(actuel, EvenementAppel.FIN_DISTANTE)
            PhaseAppel.ATTENTE -> _appel.update { it?.copy(attenteDistante = true) }
            PhaseAppel.REPRISE -> _appel.update { it?.copy(attenteDistante = false) }
            // Le « pris » d'un correspondant est destiné à ses propres appareils ; une offre de plus ne sonne pas deux fois.
            PhaseAppel.PRIS, PhaseAppel.OFFRE -> {}
        }
    }

    private fun micro(): Boolean =
        ContextCompat.checkSelfPermission(contexte, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private suspend fun permisEnEntrant(): Boolean = appelInternetPermis(wifiSeulement(), surWifi())

    /** Un autre appareil de mon compte a répondu ou refusé cet appel. */
    private fun priAilleurs(id: String) {
        val a = _appel.value
        if (a != null && a.id == id && a.etat == EtatAppel.ENTRANT && !a.accepte) {
            terminer(a, EvenementAppel.REPONDU_AILLEURS)
        } else if (a?.id != id) {
            // L'offre n'est peut-être pas encore lue : quand elle le sera, elle ne sonnera pas.
            memoriserVu(id)
        }
    }

    /**
     * Offre de redémarrage ICE d'un appel déjà établi. Elle n'est jamais présentée
     * comme un appel : sans appel correspondant, elle est ignorée.
     */
    private suspend fun relanceRecue(de: String, m: MessageAppel) {
        val a = _appel.value ?: return
        if (a.id != m.appel || a.utilisateurId != de || a.etat != EtatAppel.EN_COURS || a.connecteLe == null) return
        val mo = moteur ?: return
        val sdp = m.sdp ?: return
        when (decisionRelance(sortantOrigine = a.sortant, offreLocaleEnAttente = mo.offreLocaleEnAttente)) {
            DecisionRelance.IGNORER -> return
            DecisionRelance.ANNULER_PUIS_ACCEPTER -> try {
                mo.annulerOffreLocale()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                return
            }
            DecisionRelance.ACCEPTER -> {}
        }
        try {
            val reponse = mo.repondre(sdp)
            if (_appel.value?.id != a.id) return
            envoyer(de, MessageAppel(a.id, PhaseAppel.REPONSE, maintenant(), sdp = reponse))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // La surveillance de reconnexion réessaiera de son côté.
        }
    }

    // --- Moteur ---------------------------------------------------------------------------

    /** Vrai tant que l'appel [id] est celui en cours et qu'il n'est pas terminé. */
    private fun toujoursActif(id: String): Boolean = _appel.value?.let { it.id == id && !it.etat.termine } == true

    /**
     * Crée le moteur de l'appel [id]. Faux si l'appel s'est terminé pendant la demande des
     * serveurs ICE (raccroché, annulé par le correspondant) : sans cette vérification, le mode
     * audio de communication, le service et une PeerConnection micro ouvert restaient actifs
     * après la fin, et le moteur suivant écrasait celui-ci sans le fermer.
     */
    private suspend fun demarrerMoteur(utilisateurId: String, id: String): Boolean {
        val serveurs = serveursUtilisables(internet.serveursIceAppel())
        if (!toujoursActif(id)) return false
        audio.commencer { actualiserSorties() }
        ServiceAppel.demarrer(contexte)
        moteur = MoteurAudio(contexte, serveurs, object : EcouteurMoteur {
            override fun candidatLocal(candidat: CandidatIce) {
                ordre.launch { candidatPret(utilisateurId, candidat) }
            }

            override fun mediaEtabli() {
                ordre.launch {
                    _appel.value?.let { appliquer(it, EvenementAppel.MEDIA_ETABLI) }
                    traiterSignal(SignalReseau.ICE_REVENU)
                }
            }

            override fun connexionPerdue() {
                ordre.launch {
                    val a = _appel.value ?: return@launch
                    // Avant l'établissement de la voix, un échec ICE reste un échec d'appel ; ensuite, on tente de se reconnecter.
                    if (a.connecteLe == null) appliquer(a, EvenementAppel.ECHEC) else traiterSignal(SignalReseau.ICE_ECHEC)
                }
            }

            override fun liaisonInstable() {
                ordre.launch { traiterSignal(SignalReseau.ICE_DECONNECTE) }
            }
        })
        actualiserSorties()
        return true
    }

    private fun reinitialiserSignalisation() {
        signalisationPrete = false
        candidatsSortants.clear()
        envoiIce?.cancel()
        envoiIce = null
        dernierEnvoiIce = null
    }

    /** L'offre ou la réponse est partie : les candidats gardés en attente peuvent suivre, dans l'ordre. */
    private fun signalisationOuverte(utilisateurId: String, id: String) {
        signalisationPrete = true
        planifierEnvoiIce(utilisateurId, id)
    }

    private fun candidatPret(utilisateurId: String, c: CandidatIce) {
        val a = _appel.value ?: return
        if (candidatsSortants.size < CANDIDATS_MAX) candidatsSortants += c
        if (signalisationPrete) planifierEnvoiIce(utilisateurId, a.id)
    }

    /**
     * Envoie les candidats en attente, regroupés : un message `ice` au plus toutes
     * les 300 ms, pour rester sous les limites d'envoi du serveur (libwebrtc en
     * produit une dizaine en quelques dizaines de millisecondes). Le premier part
     * sans attendre ; ceux qui arrivent pendant l'intervalle partent ensemble.
     */
    private fun planifierEnvoiIce(utilisateurId: String, id: String) {
        if (envoiIce?.isActive == true) return
        envoiIce = ordre.launch {
            while (candidatsSortants.isNotEmpty()) {
                delay(delaiAvantEnvoiIce(dernierEnvoiIce, maintenant()))
                if (_appel.value?.id != id) return@launch
                val lot = regrouperCandidats(candidatsSortants).firstOrNull() ?: return@launch
                repeat(lot.size) { candidatsSortants.removeAt(0) }
                dernierEnvoiIce = maintenant()
                envoyer(utilisateurId, MessageAppel(id, PhaseAppel.ICE, dernierEnvoiIce!!, candidats = lot))
            }
        }
    }

    private fun memoriserVu(id: String) {
        vus += id
        if (vus.size > VUS_MAX) vus.remove(vus.first())
    }

    // --- Reconnexion (changement de réseau, ICE coupé) ----------------------------------------------

    /** Écoute le réseau par défaut tant que la voix passe : sa perte ou son changement déclenchent la reconnexion. */
    private fun ecouterReseau() {
        if (rappelReseau != null) return
        val cm = contexte.getSystemService(ConnectivityManager::class.java) ?: return
        reseauCourant = cm.activeNetwork
        reseauVu = reseauCourant != null
        val rappel = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val avant = reseauCourant
                reseauCourant = network
                // Le premier rappel décrit le réseau déjà utilisé : ce n'est pas un changement.
                val changement = if (reseauVu) avant != network else false
                reseauVu = true
                if (changement) ordre.launch { traiterSignal(SignalReseau.RESEAU_DISPONIBLE) }
            }

            override fun onLost(network: Network) {
                if (reseauCourant != network) return
                reseauCourant = null
                ordre.launch { traiterSignal(SignalReseau.RESEAU_PERDU) }
            }
        }
        if (runCatching { cm.registerDefaultNetworkCallback(rappel) }.isSuccess) rappelReseau = rappel
    }

    private fun arreterReseau() {
        val r = rappelReseau ?: return
        rappelReseau = null
        runCatching { contexte.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(r) }
    }

    private fun traiterSignal(signal: SignalReseau) {
        val a = _appel.value ?: return
        // Avant l'établissement de la voix, la connexion a son propre délai (30 s) : pas de reconnexion.
        if (a.etat != EtatAppel.EN_COURS || a.connecteLe == null) return
        if (signal == SignalReseau.ICE_REVENU) {
            finReconnexion(a.id)
            return
        }
        when (decisionRedemarrageIce(signal, reconnexionDepuis, maintenant(), reseauDisponible())) {
            DecisionIce.RIEN -> {}
            DecisionIce.ATTENDRE -> debutReconnexion(a)
            DecisionIce.REDEMARRER -> {
                debutReconnexion(a)
                redemarrerIce(a)
            }
            DecisionIce.ABANDONNER -> terminer(a, EvenementAppel.ECHEC)
        }
    }

    /** Affiche « Reconnexion… » et surveille : une tentative toutes les 5 s, abandon à 20 s. */
    private fun debutReconnexion(a: AppelInternet) {
        if (reconnexionDepuis != null) return
        reconnexionDepuis = maintenant()
        _appel.update { if (it?.id == a.id) it.copy(reconnexion = true) else it }
        surveillance?.cancel()
        surveillance = ordre.launch {
            while (true) {
                delay(INTERVALLE_REDEMARRAGE_MS)
                val courant = _appel.value?.takeIf { it.id == a.id && it.reconnexion } ?: return@launch
                when (decisionRedemarrageIce(SignalReseau.ICE_ECHEC, reconnexionDepuis, maintenant(), reseauDisponible())) {
                    DecisionIce.ABANDONNER -> {
                        terminer(courant, EvenementAppel.ECHEC)
                        return@launch
                    }
                    DecisionIce.REDEMARRER -> redemarrerIce(courant)
                    else -> {}
                }
            }
        }
    }

    private fun finReconnexion(id: String) {
        surveillance?.cancel()
        surveillance = null
        if (reconnexionDepuis == null) return
        reconnexionDepuis = null
        _appel.update { if (it?.id == id) it.copy(reconnexion = false) else it }
    }

    /**
     * Nouvelle offre du même appel avec redémarrage ICE, marquée `relance` : le
     * correspondant la traite comme une reconnexion et jamais comme un nouvel appel.
     */
    private fun redemarrerIce(a: AppelInternet) {
        val mo = moteur ?: return
        ordre.launch {
            try {
                val sdp = mo.creerOffre(redemarrageIce = true)
                if (_appel.value?.id != a.id) return@launch
                envoyer(a.utilisateurId, MessageAppel(a.id, PhaseAppel.OFFRE, maintenant(), sdp = sdp, relance = true))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // La surveillance réessaiera dans 5 s.
            }
        }
    }

    // --- Transitions ----------------------------------------------------------------------

    private fun appliquerSi(id: String, evenement: EvenementAppel) {
        ordre.launch { _appel.value?.takeIf { it.id == id }?.let { appliquer(it, evenement) } }
    }

    private fun appliquer(a: AppelInternet, evenement: EvenementAppel) {
        val apres = transition(a.etat, evenement)
        if (apres.termine) {
            terminer(a, evenement)
        } else if (apres == EtatAppel.EN_COURS) {
            if (a.connecteLe != null) return
            delai?.cancel()
            joignabilite?.cancel()
            tonalite.arreter()
            telecom.actif()
            ecouterReseau()
            _appel.value = a.copy(etat = apres, connecteLe = maintenant(), code = moteur?.code())
            // Enregistrement automatique (réglage désactivé par défaut) : le correspondant est « connu » s'il figure dans les contacts Internet.
            ordre.launch {
                runCatching {
                    val connu = internet.contactsInternet.value.values.any { it.utilisateurId == a.utilisateurId }
                    contexte.app.enregistreur.demarrerAutoInternet(a, connu)
                }
            }
        } else if (apres != a.etat) {
            _appel.value = a.copy(etat = apres, pasEncoreJoignable = false)
            // Le téléphone du correspondant sonne : retour d'appel, comme sur un appel téléphonique.
            if (apres == EtatAppel.SONNE && a.sortant) {
                joignabilite?.cancel()
                tonalite.retourAppel()
            }
        }
    }

    /** Fin de l'appel : prévient le correspondant si c'est cette personne qui décide, puis libère tout. */
    private fun terminer(precedent: AppelInternet, evenement: EvenementAppel) {
        // L'état est relu : un message a pu le modifier depuis que l'appelant l'a lu.
        val a = _appel.value?.takeIf { it.id == precedent.id && !it.etat.termine } ?: return
        val apres = transition(a.etat, evenement)
        val local = evenement == EvenementAppel.RACCROCHER || evenement == EvenementAppel.REFUSER ||
            evenement == EvenementAppel.DELAI_ABSENCE || evenement == EvenementAppel.ECHEC ||
            evenement == EvenementAppel.INJOIGNABLE
        if (local) {
            // Un appel entrant déjà accepté se termine par « fin », pas par un refus.
            val phase = if (a.etat == EtatAppel.ENTRANT && a.accepte) PhaseAppel.FIN else phaseDeFin(a.etat)
            phase?.let { envoyer(a.utilisateurId, MessageAppel(a.id, it, maintenant())) }
            // Refus ici : mes autres appareils cessent de sonner.
            if (evenement == EvenementAppel.REFUSER && a.etat == EtatAppel.ENTRANT && !a.accepte) {
                envoyer(a.utilisateurId, MessageAppel(a.id, PhaseAppel.PRIS, maintenant()))
            }
        }
        delai?.cancel()
        joignabilite?.cancel()
        surveillance?.cancel()
        surveillance = null
        tonalite.arreter()
        signalerFin(a, apres)
        reconnexionDepuis = null
        arreterReseau()
        // Le fichier de l'enregistrement se ferme avant que le moteur audio ne disparaisse.
        runCatching { contexte.app.enregistreur.arreterSi(com.finday.app.core.enregistrement.Enregistreur.cleInternet(a.id)) }
        val m = moteur
        moteur = null
        m?.couperMicro(true)
        offreRecue = null
        candidatsEntrants.clear()
        reinitialiserSignalisation()
        arreterSonnerie()
        audio.terminer()
        telecom.terminer()
        ServiceAppel.arreter(contexte)
        // Le dernier message (fin, refus) doit partir avant que la connexion se ferme.
        ordre.launch {
            kotlinx.coroutines.delay(DELAI_LIBERATION_MS)
            internet.libererConnexionAppel()
        }
        // Appelant parti (annule) ou 45 s sans réponse : la sonnerie s'arrête, une notification reste.
        val manque = a.etat == EtatAppel.ENTRANT && !a.accepte &&
            (evenement == EvenementAppel.FIN_DISTANTE || evenement == EvenementAppel.DELAI_ABSENCE)
        if (manque) signalerManque(a)
        val ailleurs = evenement == EvenementAppel.REPONDU_AILLEURS
        val connecteLe = a.connecteLe
        val duree = connecteLe?.let { ((maintenant() - it) / 1000).coerceAtLeast(0) } ?: 0L
        _appel.value = a.copy(etat = apres, ailleurs = ailleurs, reconnexion = false, enAttente = false, dureeSecondes = duree)
        // Les journaux ne gardent que l'issue : ni le nom, ni l'identifiant du correspondant.
        Journal.event("appel_internet", apres.name)
        ordre.launch {
            // Octets échangés relus avant de fermer la connexion, sans retarder l'écran de fin.
            val octets = if (m != null && connecteLe != null) withTimeoutOrNull(DELAI_STATS_MS) { m.octets() } else null
            m?.fermer()
            if (octets != null) {
                _appel.update { if (it?.id == a.id) it.copy(octetsEnvoyes = octets.first, octetsRecus = octets.second) else it }
            }
            if (!ailleurs) enregistrer(a, apres, manque, duree, octets)
        }
        nettoyage = ordre.launch {
            delay(if (connecteLe != null) DUREE_FIN_CONNECTE_MS else DUREE_FIN_MS)
            if (_appel.value?.id == a.id) _appel.value = null
        }
    }

    /** Abandonne en silence l'appel sortant qui perd une collision : rien dans le journal, le correspondant le remplace. */
    private fun abandonnerSansTrace(a: AppelInternet) {
        delai?.cancel()
        joignabilite?.cancel()
        tonalite.arreter()
        envoyer(a.utilisateurId, MessageAppel(a.id, PhaseAppel.ANNULE, maintenant()))
        moteur?.fermer()
        moteur = null
        reinitialiserSignalisation()
        audio.terminer()
        telecom.terminer()
        _appel.value = null
        // La réservation de cet appel avait demandé la connexion temps réel ; sans cette libération,
        // le compteur restait d'un cran trop haut et la connexion ne se fermait plus jamais.
        ordre.launch {
            delay(DELAI_LIBERATION_MS)
            internet.libererConnexionAppel()
        }
        Journal.event("appel_internet", "collision")
    }

    /**
     * L'offre est réellement partie : le délai « injoignable » court à partir de là.
     * Lancé avant la demande des serveurs ICE et l'ouverture de la connexion, il
     * pouvait être presque écoulé quand l'offre partait enfin sur un réseau lent, et
     * l'appel finissait « injoignable » avant que le réveil du correspondant n'aboutisse.
     */
    private fun offrePartie(id: String) {
        val a = _appel.value ?: return
        if (a.id != id || !a.sortant || a.etat != EtatAppel.SORTANT) return
        armerDelai(id, DELAI_ABSENCE_MS)
        surveillerJoignable(id)
    }

    /**
     * Le « sonne » n'a pas pu partir (connexion pas encore prête au réveil, chiffrement
     * en cours de vérification) : sans nouvel essai, le téléphone sonnait ici pendant
     * que l'appelant voyait l'appel finir « injoignable ». Nouvel essai tant que cet
     * appel sonne encore, donc 45 s au plus.
     */
    private fun relancerSonne(utilisateurId: String, m: MessageAppel) {
        ordre.launch {
            delay(DELAI_RELANCE_SONNE_MS)
            val a = _appel.value ?: return@launch
            if (a.id == m.appel && a.etat == EtatAppel.ENTRANT && !a.accepte) envoyer(utilisateurId, m.copy(date = maintenant()))
        }
    }

    /**
     * Appel sortant : tant qu'aucun téléphone du correspondant n'a sonné, l'écran
     * l'indique après quelques secondes, puis l'appel s'arrête « injoignable »
     * plutôt que d'attendre les 45 s prévues pour une sonnerie sans réponse.
     */
    private fun surveillerJoignable(id: String) {
        joignabilite?.cancel()
        joignabilite = ordre.launch {
            delay(DELAI_INDICATION_MS)
            // Diagnostic sans donnée personnelle : l'état de l'appel à chaque échéance.
            Journal.event("appel_internet", "joignable_8s_" + (_appel.value?.takeIf { it.id == id }?.etat?.name?.lowercase() ?: "autre"))
            _appel.value?.takeIf { it.id == id && it.etat == EtatAppel.SORTANT }?.let { _appel.value = it.copy(pasEncoreJoignable = true) }
            delay(DELAI_INJOIGNABLE_MS - DELAI_INDICATION_MS)
            Journal.event("appel_internet", "joignable_30s_" + (_appel.value?.takeIf { it.id == id }?.etat?.name?.lowercase() ?: "autre"))
            _appel.value?.takeIf { it.id == id && it.etat == EtatAppel.SORTANT }?.let { appliquer(it, EvenementAppel.INJOIGNABLE) }
        }
    }

    /** Signal court de l'appelant quand la ligne est occupée ou le correspondant injoignable. */
    private fun signalerFin(a: AppelInternet, apres: EtatAppel) {
        val signal = when {
            !a.sortant -> null
            apres == EtatAppel.OCCUPE -> SignalFin.OCCUPE
            apres == EtatAppel.INJOIGNABLE -> SignalFin.INJOIGNABLE
            else -> null
        }
        if (signal == null) {
            tonalite.liberer()
            return
        }
        tonalite.signaler(signal)
        ordre.launch {
            delay(DELAI_LIBERATION_TONALITE_MS)
            // Un nouvel appel a pu commencer entre-temps : il garde sa tonalité.
            if (_appel.value.let { it == null || it.id == a.id }) tonalite.liberer()
        }
    }

    private fun armerDelai(id: String, ms: Long) {
        delai?.cancel()
        delai = ordre.launch {
            delay(ms)
            _appel.value?.takeIf { it.id == id && it.etat != EtatAppel.EN_COURS }?.let {
                // Appel sortant ou entrant sans réponse : absence ; connexion média trop longue : échec.
                val sansReponse = ((it.etat == EtatAppel.SORTANT || it.etat == EtatAppel.SONNE) && !reponseRecue) ||
                    (it.etat == EtatAppel.ENTRANT && !it.accepte)
                appliquer(it, if (sansReponse) EvenementAppel.DELAI_ABSENCE else EvenementAppel.ECHEC)
            }
        }
    }

    // --- Journal ------------------------------------------------------------------------------

    /** Inscrit l'appel dans le journal des appels Internet, mêlé au journal GSM de l'onglet Appels. */
    private suspend fun enregistrer(a: AppelInternet, etat: EtatAppel, manque: Boolean, duree: Long, octets: Pair<Long, Long>?) {
        val issue = issueJournal(etat, manque)
        runCatching {
            contexte.app.db.appelsInternet().inserer(
                AppelInternetJournal(
                    id = a.id,
                    utilisateurId = a.utilisateurId,
                    nom = a.nom,
                    sortant = a.sortant,
                    issue = issue.code,
                    date = a.debutLe,
                    dureeSecondes = duree,
                    octetsEnvoyes = octets?.first ?: 0L,
                    octetsRecus = octets?.second ?: 0L,
                    nouveau = issue == IssueAppel.MANQUE,
                ),
            )
        }
    }

    /** Appel manqué sans passer par un écran d'appel : ligne occupée, réglage Wi-Fi seulement. */
    private suspend fun enregistrerManque(a: AppelInternet) {
        enregistrer(a, EtatAppel.TERMINE, manque = true, duree = 0L, octets = null)
        signalerManque(a)
    }

    /** Offre expirée découverte à la reconnexion (plus de 45 s) : appel manqué, sans sonnerie. */
    private suspend fun manqueSansSonnerie(id: String, de: String, le: Long) {
        val nom = nomDe(de)
        enregistrerManque(AppelInternet(id, de, nom, sortant = false, etat = EtatAppel.ENTRANT, debutLe = le))
    }

    // --- Divers ---------------------------------------------------------------------------

    private fun envoyer(utilisateurId: String, m: MessageAppel) {
        sortie.trySend(utilisateurId to m)
    }

    private fun maintenant() = System.currentTimeMillis()

    private suspend fun nomDe(utilisateurId: String): String {
        val connu = internet.contactsInternet.value.values.firstOrNull { it.utilisateurId == utilisateurId }?.nom
        if (!connu.isNullOrBlank()) return connu
        val serveur = withTimeoutOrNull(1_500) { internet.nomPersonne(utilisateurId).filterNotNull().first() }
        return serveur?.takeIf { it.isNotBlank() } ?: contexte.getString(R.string.appel_correspondant)
    }

    private fun ouvrirEcran(repondre: Boolean = false) {
        runCatching {
            contexte.startActivity(
                Intent(contexte, AppelActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(NotificationsAppel.EXTRA_REPONDRE, repondre),
            )
        }
    }

    private fun arreterSonnerie() {
        coupure.liberer()
        sonnerie.arreter()
    }

    /**
     * Coupe la sonnerie et la vibration de l'appel entrant sans le refuser (touche de
     * volume) : il continue de s'afficher et peut être pris jusqu'à son expiration.
     */
    fun couperSonnerie() {
        ordre.launch {
            val a = _appel.value ?: return@launch
            if (a.etat != EtatAppel.ENTRANT || a.accepte) return@launch
            arreterSonnerie()
            Journal.event("appel_internet", "sonnerie coupée")
        }
    }

    /** « Appel Internet manqué » : le nom suit le réglage d'aperçu des notifications (CDC 17). */
    private fun signalerManque(a: AppelInternet) {
        Journal.event("appel_internet", "manque")
        ordre.launch {
            val avecNom = runCatching { contexte.app.prefs.current().notificationPreview }.getOrDefault(true)
            NotificationsAppel.manque(contexte, a.utilisateurId, a.nom, avecNom)
        }
    }
}
