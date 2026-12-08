package com.finday.app.appels

import android.content.Context
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.finday.app.R
import com.finday.app.app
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
    val hautParleur: Boolean = false,
)

/** Délai laissé à la connexion média une fois l'appel accepté, avant d'abandonner. */
private const val DELAI_CONNEXION_MS = 30_000L
/** L'écran d'un appel terminé reste le temps de lire son issue. */
private const val DUREE_FIN_MS = 2_500L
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

    /** Envoi groupé des candidats ICE : au plus un message toutes les 300 ms. */
    private var envoiIce: Job? = null
    private var dernierEnvoiIce: Long? = null

    /** Appels déjà présentés : une resynchronisation qui rejoue une offre ne doit pas faire sonner deux fois. */
    private val vus = LinkedHashSet<String>()

    private val telecom = TelecomAppel(
        contexte,
        surReponse = { accepterDepuisSysteme() },
        surFin = { raccrocher() },
    )

    private val sortie = Channel<Pair<String, MessageAppel>>(Channel.UNLIMITED)

    init {
        internet.surMessageAppel = { de, le, message -> ordre.launch { recu(de, le, message) } }
        // Un seul consommateur : offre, candidats et fin partent dans l'ordre où ils ont été produits.
        ordre.launch {
            for ((utilisateur, message) in sortie) {
                val parti = internet.envoyerAppel(utilisateur, message)
                if (!parti && (message.phase == PhaseAppel.OFFRE || message.phase == PhaseAppel.REPONSE)) {
                    appliquerSi(message.appel, EvenementAppel.ECHEC)
                }
            }
        }
    }

    /** Un appel est-il en cours (ligne occupée) : Internet, ou un appel téléphonique classique. */
    fun occupe(): Boolean = _appel.value?.etat?.occupe() == true || CallManager.calls.value.isNotEmpty()

    /** Réserve la ligne : un seul appel à la fois. */
    private fun reserver(a: AppelInternet): Boolean = synchronized(verrou) {
        if (occupe()) return false
        nettoyage?.cancel()
        _appel.value = a
        true
    }

    // --- Actions de la personne ---------------------------------------------------------

    /** Lance un appel sortant. Faux si la ligne est occupée. L'autorisation du micro doit déjà être accordée. */
    fun appeler(utilisateurId: String, nom: String): Boolean {
        val id = UUID.randomUUID().toString()
        if (!reserver(AppelInternet(id, utilisateurId, nom, sortant = true, etat = EtatAppel.SORTANT))) return false
        telecom.declarer(id, nom, entrant = false)
        ordre.launch {
            try {
                reinitialiserSignalisation()
                armerDelai(id, DELAI_ABSENCE_MS)
                demarrerMoteur(utilisateurId)
                val sdp = moteur!!.creerOffre()
                if (_appel.value?.id != id) return@launch
                envoyer(utilisateurId, MessageAppel(id, PhaseAppel.OFFRE, maintenant(), sdp = sdp))
                signalisationOuverte(utilisateurId, id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                appliquerSi(id, EvenementAppel.ECHEC)
            }
        }
        return true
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
            armerDelai(a.id, DELAI_CONNEXION_MS)
            try {
                reinitialiserSignalisation()
                demarrerMoteur(a.utilisateurId)
                candidatsEntrants.forEach { moteur?.ajouterCandidat(it) }
                candidatsEntrants.clear()
                val sdp = moteur!!.repondre(offre)
                if (_appel.value?.id != a.id) return@launch
                envoyer(a.utilisateurId, MessageAppel(a.id, PhaseAppel.REPONSE, maintenant(), sdp = sdp))
                signalisationOuverte(a.utilisateurId, a.id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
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
            moteur?.couperMicro(coupe)
            _appel.update { it?.copy(microCoupe = coupe) }
        }
    }

    fun hautParleur(actif: Boolean) {
        ordre.launch {
            audio.hautParleur(actif)
            _appel.update { it?.copy(hautParleur = actif) }
        }
    }

    // --- Messages reçus -------------------------------------------------------------------

    private suspend fun recu(de: String, le: Long, m: MessageAppel) {
        val actuel = _appel.value
        if (m.phase == PhaseAppel.OFFRE) {
            // Offre trop ancienne (appel manqué) ou déjà présentée : rien à faire. Application fermée,
            // l'offre arrive ici par le réveil Firebase, qui synchronise la messagerie.
            if (!doitSonner(le, maintenant(), actuel?.id == m.appel || m.appel in vus)) return
            memoriserVu(m.appel)
            val nom = nomDe(de)
            val a = AppelInternet(m.appel, de, nom, sortant = false, etat = EtatAppel.ENTRANT)
            if (!reserver(a)) {
                envoyer(de, MessageAppel(m.appel, PhaseAppel.OCCUPE, maintenant()))
                return
            }
            offreRecue = m.sdp
            candidatsEntrants.clear()
            armerDelai(m.appel, sonnerieRestanteMs(le, maintenant()))
            envoyer(de, MessageAppel(m.appel, PhaseAppel.SONNE, maintenant()))
            telecom.declarer(m.appel, nom, entrant = true)
            // La notification plein écran (service de premier plan) annonce l'appel quand Finday n'est pas visible.
            ServiceAppel.demarrer(contexte)
            sonnerie.demarrer()
            if (internet.auPremierPlan) ouvrirEcran()
            return
        }
        // Tout le reste ne vaut que pour l'appel en cours, et de la part de son correspondant.
        if (actuel == null || actuel.id != m.appel || actuel.utilisateurId != de) return
        when (m.phase) {
            PhaseAppel.SONNE -> appliquer(actuel, EvenementAppel.SONNERIE_DISTANTE)
            PhaseAppel.REPONSE -> if (actuel.sortant) {
                try {
                    moteur?.poserReponse(m.sdp ?: return)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    appliquer(actuel, EvenementAppel.ECHEC)
                }
            }
            PhaseAppel.ICE -> for (c in m.candidats) {
                val m2 = moteur
                if (m2 != null) m2.ajouterCandidat(c) else if (candidatsEntrants.size < CANDIDATS_MAX) candidatsEntrants += c
            }
            PhaseAppel.REFUS -> appliquer(actuel, EvenementAppel.REFUS_DISTANT)
            PhaseAppel.OCCUPE -> appliquer(actuel, EvenementAppel.OCCUPE_DISTANT)
            PhaseAppel.FIN, PhaseAppel.ANNULE -> appliquer(actuel, EvenementAppel.FIN_DISTANTE)
            PhaseAppel.OFFRE -> {}
        }
    }

    // --- Moteur ---------------------------------------------------------------------------

    private suspend fun demarrerMoteur(utilisateurId: String) {
        val serveurs = serveursUtilisables(internet.serveursIceAppel())
        audio.commencer()
        ServiceAppel.demarrer(contexte)
        moteur = MoteurAudio(contexte, serveurs, object : EcouteurMoteur {
            override fun candidatLocal(candidat: CandidatIce) {
                ordre.launch { candidatPret(utilisateurId, candidat) }
            }

            override fun mediaEtabli() {
                ordre.launch { _appel.value?.let { appliquer(it, EvenementAppel.MEDIA_ETABLI) } }
            }

            override fun connexionPerdue() {
                ordre.launch { _appel.value?.let { appliquer(it, EvenementAppel.ECHEC) } }
            }
        })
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
            telecom.actif()
            _appel.value = a.copy(etat = apres, connecteLe = maintenant())
        } else if (apres != a.etat) {
            _appel.value = a.copy(etat = apres)
        }
    }

    /** Fin de l'appel : prévient le correspondant si c'est cette personne qui décide, puis libère tout. */
    private fun terminer(precedent: AppelInternet, evenement: EvenementAppel) {
        // L'état est relu : un message a pu le modifier depuis que l'appelant l'a lu.
        val a = _appel.value?.takeIf { it.id == precedent.id && !it.etat.termine } ?: return
        val apres = transition(a.etat, evenement)
        val local = evenement == EvenementAppel.RACCROCHER || evenement == EvenementAppel.REFUSER ||
            evenement == EvenementAppel.DELAI_ABSENCE || evenement == EvenementAppel.ECHEC
        if (local) {
            // Un appel entrant déjà accepté se termine par « fin », pas par un refus.
            val phase = if (a.etat == EtatAppel.ENTRANT && a.accepte) PhaseAppel.FIN else phaseDeFin(a.etat)
            phase?.let { envoyer(a.utilisateurId, MessageAppel(a.id, it, maintenant())) }
        }
        delai?.cancel()
        moteur?.fermer()
        moteur = null
        offreRecue = null
        candidatsEntrants.clear()
        reinitialiserSignalisation()
        arreterSonnerie()
        audio.terminer()
        telecom.terminer()
        ServiceAppel.arreter(contexte)
        // Appelant parti (annule) ou 45 s sans réponse : la sonnerie s'arrête, une notification reste.
        val manque = a.etat == EtatAppel.ENTRANT && !a.accepte &&
            (evenement == EvenementAppel.FIN_DISTANTE || evenement == EvenementAppel.DELAI_ABSENCE)
        if (manque) signalerManque(a)
        _appel.value = a.copy(etat = apres)
        // Les journaux ne gardent que l'issue : ni le nom, ni l'identifiant du correspondant.
        Journal.event("appel_internet", apres.name)
        nettoyage = ordre.launch {
            delay(DUREE_FIN_MS)
            if (_appel.value?.id == a.id) _appel.value = null
        }
    }

    private fun armerDelai(id: String, ms: Long) {
        delai?.cancel()
        delai = ordre.launch {
            delay(ms)
            _appel.value?.takeIf { it.id == id && it.etat != EtatAppel.EN_COURS }?.let {
                // Appel sortant ou entrant sans réponse : absence ; connexion média trop longue : échec.
                val sansReponse = it.etat == EtatAppel.SORTANT || it.etat == EtatAppel.SONNE || (it.etat == EtatAppel.ENTRANT && !it.accepte)
                appliquer(it, if (sansReponse) EvenementAppel.DELAI_ABSENCE else EvenementAppel.ECHEC)
            }
        }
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

    private fun arreterSonnerie() = sonnerie.arreter()

    /** « Appel Internet manqué » : le nom suit le réglage d'aperçu des notifications (CDC 17). */
    private fun signalerManque(a: AppelInternet) {
        Journal.event("appel_internet", "manque")
        ordre.launch {
            val avecNom = runCatching { contexte.app.prefs.current().notificationPreview }.getOrDefault(true)
            NotificationsAppel.manque(contexte, a.utilisateurId, a.nom, avecNom)
        }
    }
}
