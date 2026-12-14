package com.finday.app.unichat.donnees

import android.os.Build
import com.finday.app.core.log.Journal
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface EtatSession {
    data object Anonyme : EtatSession
    data object Connecte : EtatSession
}

/**
 * La session de l'appareil. Elle tient tant que le coffre a un jeton, lisible ou
 * non pour l'instant : seuls une déconnexion manuelle, une session compromise ou
 * un 401 confirmé par un second appel (DecisionSession) la ramènent à l'état
 * déconnecté. Un coffre momentanément illisible garde l'état connecté.
 */
class Session(
    private val reseau: Reseau,
    private val stockage: StockageJeton,
    private val pause: suspend () -> Unit = { delay(DELAI_VERIFICATION) },
) {
    private val _etat = MutableStateFlow<EtatSession>(EtatSession.Anonyme)
    val etat: StateFlow<EtatSession> = _etat.asStateFlow()

    private val _clePerdue = MutableStateFlow(false)

    /** Vrai quand la clé du Keystore est définitivement perdue : l'écran de connexion l'explique. */
    val clePerdue: StateFlow<Boolean> = _clePerdue.asStateFlow()

    @Volatile
    private var illisible = false

    private val verrouVerification = Mutex()

    init {
        appliquer(stockage.lecture(), initial = true)
    }

    /**
     * Relit le coffre : au démarrage, au déverrouillage, à la prochaine action. Un jeton
     * redevenu lisible rétablit l'état connecté ; un jeton toujours illisible ne change rien.
     */
    fun relire() = appliquer(stockage.lecture(), initial = false)

    private fun appliquer(lecture: LectureJeton, initial: Boolean) {
        when (lecture) {
            is LectureJeton.Present -> {
                illisible = false
                _clePerdue.value = false
                _etat.value = EtatSession.Connecte
            }
            LectureJeton.Illisible -> {
                // Jamais « déconnecté » sur un simple échec de lecture.
                illisible = true
                if (initial) _etat.value = EtatSession.Connecte
            }
            LectureJeton.Absent -> {
                // Un compte ne disparaît pas ici : seule la sortie d'un état « illisible » est corrigée.
                if (illisible) {
                    illisible = false
                    _etat.value = EtatSession.Anonyme
                }
            }
            LectureJeton.Perdu -> {
                illisible = false
                _clePerdue.value = true
                Journal.event("internet_session", "cle_perdue")
                val etaitConnecte = _etat.value is EtatSession.Connecte
                _etat.value = EtatSession.Anonyme
                if (etaitConnecte && !initial) surFermeture?.invoke()
            }
        }
    }

    /** Par Google, première étape : le nonce que Google placera dans son jeton. */
    suspend fun nonce(): NonceNatif = appel { reseau.api.nonce() }.getOrThrow()

    /** Seconde étape : le jeton Google contre une session UniChat. */
    suspend fun connecter(etat: String, jetonGoogle: String) {
        val session = appel { reseau.api.connexion(ConnexionNatif(etat, jetonGoogle, nomAppareil())) }.getOrThrow()
        ouvrir(session.jeton)
    }

    /** Par numéro : le code reçu par SMS contre une session (le compte se crée s'il n'existe pas). */
    suspend fun demanderCodeConnexion(numero: String): DemandeConnexionTelephone =
        appel { reseau.api.demanderConnexionTelephone(DemandeTelephone(numero)) }.getOrThrow()

    suspend fun connecterParTelephone(demande: String, code: String) {
        val session = appel { reseau.api.connexionTelephone(ConnexionTelephone(demande, code, nomAppareil())) }.getOrThrow()
        ouvrir(session.jeton)
    }

    private fun ouvrir(jeton: String) {
        stockage.ecrire(jeton)
        illisible = false
        _clePerdue.value = false
        _etat.value = EtatSession.Connecte
    }

    /**
     * Déconnexion volontaire : l'appareil oublie la session tout de suite, sans attendre
     * le réseau. Rend l'en-tête d'autorisation de la session close, pour prévenir le
     * serveur ensuite ; null si le coffre ne le laissait pas lire.
     */
    fun fermer(): String? {
        val autorisation = (stockage.lecture() as? LectureJeton.Present)?.let { "Bearer ${it.jeton}" }
        oublier(MOTIF_MANUEL)
        return autorisation
    }

    /** Fin de session côté serveur, au mieux : sans réponse, la session y expire d'elle-même. */
    suspend fun prevenirServeur(autorisation: String) {
        appel { reseau.api.deconnexion(autorisation) }
    }

    /** Branché par la façade : la session fermée, l'espace du compte s'arrête (temps réel compris). */
    var surFermeture: (() -> Unit)? = null

    /** Le motif est consigné au journal, sans autre donnée. */
    fun oublier(motif: String) {
        Journal.event("internet_session_oubliee", motif)
        stockage.ecrire(null)
        illisible = false
        surFermeture?.invoke()
        _etat.value = EtatSession.Anonyme
    }

    /**
     * Un appel qui exige la session. Un 401 ne la ferme pas à lui seul : voir [apresRefus].
     */
    suspend fun <T> connecte(bloc: suspend () -> T): Result<T> = appel(bloc).onFailure {
        if (it is ErreurServeur) apresRefus(it)
    }

    /**
     * Un refus du serveur à un appel authentifié. La session n'est oubliée que si le serveur
     * la déclare compromise, ou si un second appel (GET /api/moi, après une courte pause)
     * répond aussi 401. Les appels simultanés se partagent la même vérification.
     */
    suspend fun apresRefus(refus: ErreurServeur) {
        if (refus.statut != 401 || _etat.value is EtatSession.Anonyme) return
        verrouVerification.withLock {
            if (_etat.value is EtatSession.Anonyme) return
            val motif = DecisionSession.motifOubli(refus) {
                pause()
                appel { reseau.api.moi() }.exceptionOrNull()
            }
            if (motif != null) oublier(motif) else Journal.event("internet_session", "401_ecarte")
        }
    }

    companion object {
        const val MOTIF_MANUEL = "deconnexion_manuelle"
        private const val DELAI_VERIFICATION = 4_000L
    }
}

/** « Samsung SM-A155F » : ce qu'on lit dans la liste des appareils connectés, sur le web comme ici. */
fun nomAppareil(fabricant: String = Build.MANUFACTURER, modele: String = Build.MODEL): String {
    val marque = fabricant.replaceFirstChar { it.uppercase() }
    val nom = if (modele.startsWith(fabricant, ignoreCase = true)) modele else "$marque $modele"
    return nom.take(80)
}
