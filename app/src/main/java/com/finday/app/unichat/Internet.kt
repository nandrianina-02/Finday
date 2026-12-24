package com.finday.app.unichat

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.UserManager
import com.finday.app.R
import com.finday.app.core.log.Journal
import com.finday.app.unichat.chiffrement.deriver
import com.finday.app.unichat.chiffrement.empreinteSha256
import com.finday.app.unichat.chiffrement.texteVersOctets
import com.finday.app.unichat.chiffrement.versHex
import com.finday.app.unichat.donnees.AjoutContact
import com.finday.app.unichat.donnees.AjoutMembres
import com.finday.app.unichat.donnees.MajGroupe
import com.finday.app.unichat.donnees.SuppressionCompte
import com.finday.app.unichat.donnees.Base
import com.finday.app.unichat.donnees.CarteProfil
import com.finday.app.unichat.donnees.CodeTelephone
import com.finday.app.unichat.donnees.CreationGroupe
import com.finday.app.unichat.donnees.Coffre
import com.finday.app.unichat.donnees.ConnexionAnnulee
import com.finday.app.unichat.donnees.DemandeConnexionTelephone
import com.finday.app.unichat.donnees.DemandeDecouverte
import com.finday.app.unichat.donnees.DemandeTelephone
import com.finday.app.unichat.donnees.ErreurServeur
import com.finday.app.unichat.donnees.EspaceCompte
import com.finday.app.unichat.donnees.EtatChiffrement
import com.finday.app.unichat.donnees.EtatConnexion
import com.finday.app.unichat.donnees.EtatSession
import com.finday.app.unichat.donnees.JetonFcm
import com.finday.app.unichat.donnees.appel
import com.finday.app.unichat.donnees.UniChatApi
import com.finday.app.unichat.donnees.JsonUniChat
import com.finday.app.unichat.donnees.MajProfil
import com.finday.app.unichat.donnees.MajTrouvableParEmail
import com.finday.app.unichat.donnees.TypeRecherche
import com.finday.app.unichat.donnees.typeRecherche
import com.finday.app.unichat.donnees.Moi
import com.finday.app.unichat.donnees.Reseau
import com.finday.app.unichat.donnees.Session
import com.finday.app.unichat.donnees.conversationDirecte
import com.finday.app.unichat.donnees.entier
import com.finday.app.unichat.donnees.jetonGoogle
import com.finday.app.unichat.donnees.messageErreur
import com.finday.app.unichat.donnees.objet
import com.finday.app.unichat.donnees.normaliserTelephone
import com.finday.app.unichat.donnees.rechercheValide
import com.finday.app.unichat.donnees.texte
import com.finday.app.unichat.donnees.texteOuNul
import com.finday.app.unichat.donnees.vrai
import com.google.android.gms.tasks.Task
import java.io.File
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Adresse du serveur : la même que celle de l'application UniChat
 * (BuildConfig.SERVEUR d'UniChat), puisque les deux applications partagent
 * comptes, clés et messages.
 */
private const val SERVEUR = "https://unichat.unichat-server.workers.dev/"

/** Taille d'un envoi à la découverte : MAX_PREFIXES du serveur (packages/shared/src/decouverte.ts). */
private const val PREFIXES_PAR_PAQUET = 2000
private const val LONGUEUR_PREFIXE = 6
private const val JOUR = 24 * 60 * 60 * 1000L
private const val RAFRAICHISSEMENT_DECOUVERTE = 6 * 60 * 60 * 1000L

sealed interface EtatCompte {
    data object Deconnecte : EtatCompte

    /** Le code a été demandé pour ce numéro (forme +2613XXXXXXXX) : il reste à le saisir. */
    data class CodeEnvoye(val numero: String) : EtatCompte

    /**
     * Connecté, mais le compte n'a pas de nom d'utilisateur : il en faut un
     * avant tout (c'est par lui que les autres trouvent la personne).
     * Ajout par rapport au schéma de trois états : sans lui l'écran ne
     * saurait pas quand proposer choisirNom.
     */
    data class NomRequis(val utilisateurId: String, val numero: String) : EtatCompte

    /**
     * Connecté (par Google, le plus souvent), mais le compte n'a pas de numéro
     * vérifié : sans lui, les contacts du répertoire ne trouvent pas la
     * personne et Finday ne sait pas la relier à ses discussions par SMS.
     */
    data class NumeroRequis(val utilisateurId: String, val nom: String) : EtatCompte

    /** Le code a été demandé pour ce numéro (forme +2613XXXXXXXX) : il reste à le saisir. */
    data class NumeroEnVerification(val utilisateurId: String, val numero: String) : EtatCompte

    data class Connecte(val utilisateurId: String, val numero: String, val nom: String) : EtatCompte
}

sealed interface Resultat {
    data object Reussi : Resultat

    /** message est déjà en langue de l'interface ; code est le code stable du serveur, s'il y en a un. */
    data class Echec(val message: String, val code: String? = null) : Resultat
}

/**
 * Résultat du bouton « Tester les notifications ». Il sépare les causes qui se ressemblent
 * toutes du côté de l'utilisateur (rien n'arrive) : refus de Google, clé du serveur d'un
 * autre projet Firebase, notifications coupées dans Android, ou téléphone qui retient le réveil.
 */
sealed interface DiagnosticNotifications {
    /** Google a accepté : la notification d'essai doit arriver ; sinon c'est le téléphone qui la retient. */
    data class Envoye(val economieBatterie: Boolean) : DiagnosticNotifications
    data class ProjetDifferent(val serveur: String, val application: String) : DiagnosticNotifications
    data class Refuse(val code: String) : DiagnosticNotifications
    data object AucunAppareil : DiagnosticNotifications
    data object CoupeesDansAndroid : DiagnosticNotifications
    data class Echec(val message: String) : DiagnosticNotifications
}

/** Résultat de [Internet.chercherComptes] : les comptes trouvés (liste vide si rien ne correspond), ou un message déjà en langue de l'interface. */
sealed interface ResultatCherche {
    data class Trouves(val cartes: List<com.finday.app.unichat.donnees.CarteProfil>) : ResultatCherche
    data class Echec(val message: String) : ResultatCherche
}

/** Un compte Internet trouvé dans le répertoire (clé de la map de decouvrir : le numéro normalisé). */
@Serializable
data class ContactInternet(val utilisateurId: String, val nom: String, val pseudo: String?, val numero: String)

enum class EtatMessageInternet {
    /** Écrit ici, pas encore confirmé par le serveur. */
    ATTENTE,
    ENVOYE,
    REMIS,
    LU,
    ECHEC,

    /** Message reçu d'un correspondant. */
    RECU,

    /** Reçu mais impossible à ouvrir sur cet appareil (clé absente) : son texte est vide. */
    ILLISIBLE,

    /** Supprimé par son auteur pour tout le monde : son texte est vide. */
    SUPPRIME,
}

/** de : identifiant du compte auteur. date : millisecondes depuis 1970. */
data class MessageInternet(
    val id: String,
    val de: String,
    val texte: String,
    val date: Long,
    val sortant: Boolean,
    val etat: EtatMessageInternet,
    /** Nom de l'auteur, renseigné pour les messages reçus d'un groupe ; vide s'il n'est pas encore connu. */
    val auteur: String = "",
    /** Dates (ms) des accusés de remise et de lecture d'un message sortant ; 0 tant qu'ils ne sont pas arrivés. */
    val remisLe: Long = 0L,
    val luLe: Long = 0L,
    /** Libellé du compte d'origine pour un message lu dans la base d'un ancien compte (lecture seule) ; null pour le compte ouvert. */
    val compteArchive: String? = null,
    /** Réactions regroupées par caractère (CDC 14.3 : jamais pour un SMS). */
    val reactions: List<GroupeReaction> = emptyList(),
    /** Message auquel celui-ci répond, s'il y en a un. */
    val citation: CitationInternet? = null,
    /** Texte modifié par son auteur après l'envoi. */
    val modifie: Boolean = false,
)

/** Une discussion de groupe Internet, telle que la liste des conversations la montre. */
data class ConversationGroupe(
    val id: String,
    val nom: String,
    val dernierTexte: String,
    val date: Long,
    val nonLus: Int,
    val epinglee: Boolean = false,
    val archivee: Boolean = false,
    val muette: Boolean = false,
)

/** Issue d'une création de groupe : l'identifiant du groupe, ou le message à montrer. */
sealed interface ResultatGroupe {
    data class Cree(val id: String) : ResultatGroupe

    data class Echec(val message: String) : ResultatGroupe
}

data class ConversationInternet(
    val utilisateurId: String,
    val nom: String,
    val dernierTexte: String,
    val date: Long,
    val nonLus: Int,
    val dernierSortant: Boolean,
    /** Vrai si le dernier message de la discussion, écrit ici, n'a pas pu partir. */
    val dernierEnEchec: Boolean = false,
    /** Réglages de la discussion, partagés avec mes autres appareils comme sur le web. */
    val epinglee: Boolean = false,
    val archivee: Boolean = false,
    val muette: Boolean = false,
)

/** Un message arrivé pendant une synchronisation en arrière-plan : de quoi bâtir une notification. */
/** Ce que la notification affiche dès le réveil, avant la synchronisation ([Internet.apercuReveil]). */
data class ApercuReveil(val nom: String, val groupeId: String?, val nomGroupe: String, val muette: Boolean)

data class MessageRecu(
    val id: String,
    val utilisateurId: String,
    val nom: String,
    val texte: String,
    val date: Long,
    /** Renseignés pour un message de groupe : la notification porte le nom du groupe et s'ouvre sur lui. */
    val groupeId: String? = null,
    val nomGroupe: String = "",
)

/**
 * Un message Internet trouvé par la recherche globale. Une discussion à deux porte
 * [utilisateurId] (l'autre personne), un groupe porte [groupeId] ; [nom] est celui
 * de la personne ou du groupe, vide tant qu'il n'est pas connu.
 */
data class ResultatRecherche(val message: MessageInternet, val utilisateurId: String?, val groupeId: String?, val nom: String)

@Serializable
private class CacheDecouverte(
    val le: Long = 0,
    /** Empreintes déjà interrogées : on ne garde pas les numéros du répertoire en clair. */
    val interroges: Set<String> = emptySet(),
    val trouves: Map<String, ContactInternet> = emptyMap(),
)

/**
 * Façade unique de la messagerie Internet de Finday : le compte (connexion
 * par numéro), la découverte des contacts, les messages chiffrés de bout en
 * bout et le réveil par Firebase. Les écrans ne voient que ceci ; le
 * protocole (X3DH, Double Ratchet) et le réseau restent dans les paquets
 * chiffrement et donnees, repris d'UniChat tels quels pour rester compatibles.
 *
 * Tout est paresseux : le conteneur est construit avant le premier
 * déverrouillage (CDC 19), moment où le stockage chiffré n'est pas lisible.
 */
class Internet(context: Context, private val scope: CoroutineScope) {
    private val contexte = context.applicationContext

    private val coffre by lazy { Coffre(contexte) }
    private val reseau by lazy { Reseau(SERVEUR, coffre) }
    private val session by lazy { Session(reseau, coffre).also { it.surFermeture = ::apresFermeture } }
    private val prefs by lazy { contexte.getSharedPreferences("unichat_internet", Context.MODE_PRIVATE) }

    /** Discussions gardées des comptes qui ne sont pas (ou plus) ouverts : lecture seule, sans réseau. */
    val archives by lazy { ArchivesInternet(contexte) }

    /** Comptes bloqués et signalements (Blocages.kt). */
    val blocages by lazy { BlocagesInternet(contexte, this) }

    private val _etat = MutableStateFlow<EtatCompte>(
        runCatching { etatEnregistre() }.getOrDefault(EtatCompte.Deconnecte),
    )
    val etat: StateFlow<EtatCompte> = _etat.asStateFlow()

    private val _telephones = MutableStateFlow(runCatching { telephonesEnregistres() }.getOrDefault(emptyList()))

    /** Numéros vérifiés du compte (+261...), le principal d'abord : jusqu'à deux pour un téléphone à double SIM. */
    val telephones: StateFlow<List<String>> = _telephones.asStateFlow()

    private val _trouvableParEmail = MutableStateFlow<Boolean?>(runCatching { trouvableEmailEnregistre() }.getOrNull())

    /**
     * Les autres comptes me trouvent par mon adresse e-mail. Null pour un compte
     * sans adresse (ouvert par son numéro) : le réglage n'a alors pas d'objet.
     */
    val trouvableParEmail: StateFlow<Boolean?> = _trouvableParEmail.asStateFlow()

    private val _numeroSecondaire = MutableStateFlow<String?>(null)

    /** Numéro secondaire dont le code a été demandé et attend d'être lu dans le SMS ; null sinon. */
    val numeroSecondaireEnVerification: StateFlow<String?> = _numeroSecondaire.asStateFlow()

    private val _chiffrement = MutableStateFlow(EtatChiffrement.PREPARATION)

    /**
     * Les clés de cet appareil. A_RELIER : le compte existe déjà sur un autre
     * appareil ; l'envoi et la lecture restent impossibles tant que
     * [relierAppareil] n'a pas reçu l'identité du compte.
     */
    val chiffrement: StateFlow<EtatChiffrement> = _chiffrement.asStateFlow()

    private val espace = MutableStateFlow<EspaceCompte?>(null)
    private val verrouEspace = Mutex()
    private val verrouSynchro = Mutex()
    private val verrouDecouverte = Mutex()

    @Volatile
    private var premierPlan = false

    /** Vrai tant que le temps réel est demandé (Finday visible) : le réveil Firebase n'a alors rien à annoncer. */
    val auPremierPlan: Boolean get() = premierPlan

    @Volatile
    private var demande: DemandeConnexionTelephone? = null

    private val _messagerieAutorisee = MutableStateFlow(true)

    /**
     * Faux quand l'administration d'UniChat a suspendu la messagerie Internet
     * (config Finday, messagerieInternet) : tout part alors par SMS. Les
     * messages déjà reçus restent lisibles.
     */
    val messagerieAutorisee: StateFlow<Boolean> = _messagerieAutorisee.asStateFlow()

    /** Branché par le conteneur : la configuration à distance a changé. */
    fun autoriserMessagerie(autorisee: Boolean) {
        _messagerieAutorisee.value = autorisee
    }

    /**
     * Déconnexion volontaire, branchée par l'application. [aLaDeconnexion] s'exécute
     * tout de suite, hors réseau (la synchronisation web s'arrête) ; [apresDeconnexion]
     * reçoit ensuite, en arrière-plan, l'en-tête d'autorisation de la session close pour
     * effacer les copies du serveur (CDC 17 : désactiver, c'est effacer).
     */
    var aLaDeconnexion: (() -> Unit)? = null
    var apresDeconnexion: (suspend (autorisation: String) -> Unit)? = null

    private val _contacts = MutableStateFlow<Map<String, ContactInternet>>(emptyMap())

    /**
     * Contacts du répertoire joignables par Internet, par numéro normalisé
     * (+2613XXXXXXXX) : dernier résultat de [decouvrir], pour l'interface.
     */
    val contactsInternet: StateFlow<Map<String, ContactInternet>> get() = _joignables

    // Associations faites à la main (compte sans numéro vers un contact), gardées sur ce téléphone : voir Associations.
    private val prefsAssociations by lazy { contexte.getSharedPreferences("unichat_associations", Context.MODE_PRIVATE) }
    private val _associations = MutableStateFlow<Map<String, AssociationContact>>(emptyMap())
    val associations: StateFlow<Map<String, AssociationContact>> = _associations.asStateFlow()

    /** Les comptes découverts par leur numéro, plus ceux que l'utilisateur a rattachés à un contact. */
    private val _joignables = MutableStateFlow<Map<String, ContactInternet>>(emptyMap())

    private fun recomposer() {
        _joignables.value = Associations.injecter(_contacts.value, _associations.value) { id ->
            val annuaire = espace.value?.annuaire
            annuaire?.nomPersonne(id) to annuaire?.pseudoPersonne(id)
        }
    }

    init {
        val um = contexte.getSystemService(UserManager::class.java)
        if (um == null || um.isUserUnlocked) {
            // Préférences en stockage chiffré : lues seulement après le premier déverrouillage.
            _contacts.value = runCatching { lireCacheDecouverte().trouves }.getOrDefault(emptyMap())
            _associations.value = runCatching { Associations.lire(prefsAssociations.getString(CLE_ASSOCIATIONS, null)) }.getOrDefault(emptyMap())
            recomposer()
            scope.launch { runCatching { restaurer() } }
        }
    }

    /**
     * Compte Internet d'un numéro du répertoire, d'après la dernière découverte.
     * Une adresse interne (« unichat:<id> », compte sans numéro connu) se
     * résout directement : son « numéro » reste l'adresse interne, jamais un
     * numéro composable.
     */
    fun contactPour(numero: String?): ContactInternet? {
        if (numero == null) return null
        AdresseInterne.idCompte(numero)?.let { id ->
            val annuaire = espace.value?.annuaire
            return ContactInternet(id, annuaire?.nomPersonne(id) ?: "", annuaire?.pseudoPersonne(id), numero)
        }
        return normaliserTelephone(numero)?.let { _joignables.value[it] }
    }

    /** Nom UniChat d'un compte, suivi dans la base (null tant que le serveur ne l'a pas donné). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun nomPersonne(utilisateurId: String): Flow<String?> =
        espace.flatMapLatest { e ->
            if (e == null) {
                // Aucun compte ouvert : le nom vient de la base d'un compte gardé.
                lireArchives(null) { anciens -> archives.nomPersonne(anciens, utilisateurId) }
            } else {
                if (e.annuaire.nomPersonne(utilisateurId) == null) scope.launch { runCatching { e.annuaire.completer(listOf(utilisateurId)) } }
                e.base.version.map { e.annuaire.nomPersonne(utilisateurId) }
            }
        }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /**
     * Appel authentifié à l'API, pour les fonctions Finday qui vivent hors de
     * cette façade (configuration, annonces, synchronisation web, commandes).
     * Un refus 401 ferme la session, comme pour tout autre appel.
     */
    suspend fun <T> api(bloc: suspend UniChatApi.() -> T): Result<T> = session.connecte { reseau.api.bloc() }

    /**
     * Clé de la synchronisation web (FINDAY.md section 2), tirée de l'identité du
     * compte : la même sur tous les appareils reliés, jamais envoyée au
     * serveur. Null tant que cet appareil n'a pas l'identité (A_RELIER) ou
     * que les clés ne sont pas prêtes : rien ne se lit ni ne s'écrit alors.
     */
    suspend fun cleSynchronisation(): ByteArray? {
        if (!connecte()) return null
        val e = espace.value ?: ouvrirEspace() ?: return null
        if (_chiffrement.value != EtatChiffrement.PRET) return null
        val identite = e.cles.identite() ?: return null
        return deriver(identite.echange.secrete, ByteArray(32), "Finday-sync-v1", 32)
    }

    // --- Compte ----------------------------------------------------------------------

    /** Vrai quand la clé du Keystore est perdue : la reconnexion est alors la seule issue, et l'écran le dit. */
    val cleSessionPerdue: StateFlow<Boolean> by lazy { session.clePerdue }

    /**
     * Au démarrage, au déverrouillage et à chaque retour au premier plan : le coffre est relu
     * (il a pu être illisible avant), l'état enregistré rétabli, le compte relu s'il manquait et
     * le jeton Firebase réinscrit au plus une fois par heure. Ne déconnecte jamais.
     */
    fun reprendre() {
        // Hors du fil principal : une lecture du coffre en difficulté réessaie plusieurs fois.
        scope.launch(Dispatchers.IO) {
            runCatching {
                session.relire()
                if (_etat.value is EtatCompte.Deconnecte && connecte()) {
                    _etat.value = etatEnregistre()
                    if (_telephones.value.isEmpty()) _telephones.value = telephonesEnregistres()
                }
            }
            if (!connecte()) return@launch
            if (_etat.value is EtatCompte.Deconnecte) runCatching { restaurer() }
            if (System.currentTimeMillis() - derniereInscription > INTERVALLE_INSCRIPTION) garantirJeton()
        }
    }

    /** Vrai si cet appareil détient un jeton de session (sans appel réseau). */
    fun connecte(): Boolean = runCatching { session.etat.value is EtatSession.Connecte }.getOrDefault(false)

    /** Première étape : un code part par SMS vers ce numéro (mobile malgache, formes locales acceptées). */
    suspend fun demanderCode(numero: String): Resultat {
        val normalise = normaliserTelephone(numero) ?: return Resultat.Echec(contexte.getString(R.string.internet_numero_invalide), "numero_invalide")
        return try {
            val d = session.demanderCodeConnexion(normalise)
            demande = d
            _etat.value = EtatCompte.CodeEnvoye(d.numero)
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            echec(e)
        }
    }

    /** Revient à l'écran du numéro sans consommer le code. */
    fun annulerCode() {
        demande = null
        if (_etat.value is EtatCompte.CodeEnvoye) _etat.value = EtatCompte.Deconnecte
    }

    /**
     * Seconde étape : le code contre une session (le compte se crée au besoin).
     * À la première connexion de l'appareil, ses clés de chiffrement sont
     * créées et publiées dans l'annuaire du serveur (ClesAppareil.preparer),
     * comme le fait l'application UniChat.
     */
    suspend fun verifierCode(code: String): Resultat {
        val d = demande ?: return Resultat.Echec(contexte.getString(R.string.internet_code_a_demander), "sans_demande")
        if (System.currentTimeMillis() > d.expireLe) return Resultat.Echec(contexte.getString(R.string.internet_code_expire), "code_expire")
        return try {
            session.connecterParTelephone(d.demande, code.filter { it.isDigit() })
            demande = null
            finirConnexion()
            Journal.event("internet_connexion", "ok")
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            echec(e)
        }
    }

    /**
     * Connexion avec un compte UniChat existant, par Google : le serveur
     * délivre un nonce, Google le place dans le jeton d'identité, et le
     * serveur le vérifie avant d'ouvrir la session. L'activité sert d'ancrage
     * à la feuille de choix du compte. Une feuille fermée par la personne
     * rend un échec au message vide : l'écran n'a rien à afficher.
     */
    suspend fun connecterGoogle(activite: Activity): Resultat {
        return try {
            val nonce = session.nonce()
            val jeton = jetonGoogle(activite, nonce.nonce)
            session.connecter(nonce.etat, jeton)
            finirConnexion()
            Journal.event("internet_connexion", "google")
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: ConnexionAnnulee) {
            Resultat.Echec("", "annulee")
        } catch (e: Exception) {
            echec(e)
        }
    }

    /**
     * Suite commune aux deux connexions : le compte est lu, l'espace ouvert
     * (clés publiées, ou A_RELIER si le compte existe déjà ailleurs).
     */
    private suspend fun finirConnexion() {
        try {
            var moi: Result<Moi> = session.connecte { reseau.api.moi() }
            // Une coupure brève ne doit pas laisser une session ouverte sans compte lu.
            repeat(REPRISES_PROFIL) {
                if (moi.isSuccess || moi.exceptionOrNull() is ErreurServeur) return@repeat
                delay(DELAI_REPRISE_PROFIL)
                moi = session.connecte { reseau.api.moi() }
            }
            ranger(moi.getOrThrow())
            ouvrirEspace()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // La session, elle, est valable : on ne l'oublie pas (une nouvelle connexion en créerait une
            // seconde, orpheline). Le compte sera lu au prochain démarrage (reprendre).
            Journal.event("internet_connexion", "profil_non_lu_" + e.javaClass.simpleName)
            throw e
        }
    }

    /**
     * Associe un numéro au compte connecté : un code part par SMS vers ce
     * numéro. Le serveur refuse un numéro qui appartient déjà à un compte
     * ouvert par numéro, et son message est rendu tel quel.
     */
    suspend fun ajouterNumero(numero: String): Resultat {
        val normalise = normaliserTelephone(numero) ?: return Resultat.Echec(contexte.getString(R.string.internet_numero_invalide), "numero_invalide")
        val id = moiId() ?: return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        if (!connecte()) return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        return try {
            val moi = session.connecte { reseau.api.demanderTelephone(DemandeTelephone(normalise)) }.getOrThrow()
            _etat.value = EtatCompte.NumeroEnVerification(id, moi.verificationTelephone?.numero ?: normalise)
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            echec(e)
        }
    }

    /** Le code reçu par SMS contre le numéro vérifié du compte : l'état devient Connecte (ou NomRequis, sans nom d'utilisateur). */
    suspend fun verifierNumero(code: String): Resultat {
        if (_etat.value !is EtatCompte.NumeroEnVerification) {
            return Resultat.Echec(contexte.getString(R.string.internet_code_a_demander), "sans_demande")
        }
        return try {
            val moi = session.connecte { reseau.api.verifierTelephone(CodeTelephone(code.filter { it.isDigit() })) }.getOrThrow()
            ranger(moi)
            Journal.event("internet_numero", "verifie")
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            echec(e)
        }
    }

    /**
     * Rattache le numéro de la SIM 2 au compte déjà connecté : un code part par
     * SMS vers ce numéro, qui arrive sur ce téléphone (Finday le lit dans la
     * boîte de réception, jamais saisi à la main). Le serveur refuse un numéro
     * pris par un autre compte, ou un compte qui en a déjà deux.
     */
    suspend fun ajouterNumeroSecondaire(numero: String): Resultat {
        val normalise = normaliserTelephone(numero) ?: return Resultat.Echec(contexte.getString(R.string.internet_numero_invalide), "numero_invalide")
        if (_etat.value !is EtatCompte.Connecte || !connecte()) return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        if (normalise in _telephones.value || _telephones.value.size >= 2) {
            return Resultat.Echec(contexte.getString(R.string.internet_numero_deja_rattache), "numero_deja_rattache")
        }
        return try {
            session.connecte { reseau.api.demanderTelephoneSecondaire(DemandeTelephone(normalise)) }.getOrThrow()
            _numeroSecondaire.value = normalise
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            echec(e)
        }
    }

    /** Le code lu dans le SMS contre le numéro secondaire : il rejoint alors la liste des numéros du compte. */
    suspend fun verifierNumeroSecondaire(code: String): Resultat {
        if (_numeroSecondaire.value == null) {
            return Resultat.Echec(contexte.getString(R.string.internet_code_a_demander), "sans_demande")
        }
        return try {
            val moi = session.connecte { reseau.api.verifierTelephoneSecondaire(CodeTelephone(code.filter { it.isDigit() })) }.getOrThrow()
            _numeroSecondaire.value = null
            ranger(moi)
            Journal.event("internet_numero_secondaire", "verifie")
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            echec(e)
        }
    }

    /** Abandonne l'ajout en cours sans consommer le code. */
    fun annulerNumeroSecondaire() {
        _numeroSecondaire.value = null
    }

    /** Retire le numéro secondaire du compte ; le principal ne se retire pas d'ici. */
    suspend fun retirerNumeroSecondaire(numero: String): Resultat {
        if (_etat.value !is EtatCompte.Connecte || !connecte()) return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        if (_telephones.value.firstOrNull() == numero) return Resultat.Echec(contexte.getString(R.string.internet_numero_principal), "numero_principal")
        return try {
            val moi = session.connecte { reseau.api.retirerTelephone(numero.replace("+", "%2B")) }.getOrThrow()
            ranger(moi)
            Journal.event("internet_numero_secondaire", "retire")
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            echec(e)
        }
    }

    /** Revient à la saisie du numéro sans consommer le code. */
    fun annulerNumero() {
        val e = _etat.value
        if (e is EtatCompte.NumeroEnVerification) {
            _etat.value = EtatCompte.NumeroRequis(e.utilisateurId, prefs.getString(CLE_NOM, "") ?: "")
        }
    }

    /**
     * Relie cet appareil à un compte déjà utilisé ailleurs : [contenuQr] est
     * le code lu sur l'écran d'un appareil déjà relié (LiaisonAppareil). Les
     * clés du compte arrivent chiffrées de bout en bout, puis l'historique ;
     * [etape] reçoit la progression, déjà en langue de l'interface (elle peut
     * être appelée hors du fil principal). À la fin, les clés sont relues et
     * le chiffrement passe à PRET, comme dans l'application UniChat.
     */
    suspend fun relierAppareil(contenuQr: String, etape: (String) -> Unit): Resultat {
        if (!connecte()) return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        if (_chiffrement.value != EtatChiffrement.A_RELIER) {
            return Resultat.Echec(contexte.getString(R.string.internet_erreur_reessayer), "pas_a_relier")
        }
        return try {
            val e = ouvrirEspace() ?: return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
            // L'archive d'historique est déchiffrée et rangée en base : hors du fil principal.
            withContext(Dispatchers.IO) { e.liaison.relier(contenuQr, etape) }
            preparerEspace(e)
            Journal.event("internet_liaison", "ok")
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Journal.event("internet_liaison", e.javaClass.simpleName)
            echec(e)
        }
    }

    /**
     * Finday s'utilise seul : cet appareil crée sa propre identité de
     * chiffrement au lieu de recevoir celle d'un autre appareil. Les autres
     * appareils du compte sont effacés côté serveur et devront être reliés de
     * nouveau. Un 403 « reconnexion_requise » revient dans [Resultat.Echec.code].
     */
    suspend fun utiliserCeTelephone(): Resultat {
        if (!connecte()) return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        if (_chiffrement.value != EtatChiffrement.A_RELIER) {
            return Resultat.Echec(contexte.getString(R.string.internet_erreur_reessayer), "pas_a_relier")
        }
        return try {
            val e = ouvrirEspace() ?: return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
            e.cles.reinitialiser()
            preparerEspace(e)
            Journal.event("internet_cles", "reinitialisees")
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Journal.event("internet_cles", e.javaClass.simpleName)
            echec(e)
        }
    }

    /**
     * Rôle donneur : [contenuQr] est le code affiché par UniChat web, qui n'a
     * pas encore les clés. Finday lui transmet l'identité du compte, scellée
     * sous une clé que seuls les deux appareils connaissent. Rien à envoyer
     * comme historique : les messages Internet restent sur les appareils.
     */
    /**
     * Le code lu vient-il d'un navigateur qui attend d'être connecté (écran de
     * connexion d'UniChat web) ? Rend ce qu'il faut montrer pour confirmer,
     * ou null : code d'une liaison ordinaire, ou serveur injoignable (la
     * liaison habituelle dira alors ce qui ne va pas).
     */
    suspend fun connexionNavigateurEnAttente(contenuQr: String): com.finday.app.unichat.donnees.InfosConnexionQr? {
        val code = com.finday.app.unichat.chiffrement.lireCode(contenuQr) ?: return null
        if (code.role != com.finday.app.unichat.chiffrement.RoleLiaison.RECEVEUR || !connecte()) return null
        return api { infosConnexionQr(code.canal) }.getOrNull()
    }

    /** Connecte le navigateur à ce compte : sa session s'ouvre, la liaison donneur suit. */
    suspend fun approuverConnexionNavigateur(contenuQr: String): Resultat {
        val code = com.finday.app.unichat.chiffrement.lireCode(contenuQr)
            ?: return Resultat.Echec(contexte.getString(R.string.internet_erreur_reessayer), "code_invalide")
        return api { approuverConnexionQr(code.canal) }.fold(
            onSuccess = {
                Journal.event("internet_connexion_qr", "approuvee")
                Resultat.Reussi
            },
            onFailure = { echec(it) },
        )
    }

    suspend fun donnerAppareil(contenuQr: String, etape: (String) -> Unit): Resultat {
        if (!connecte()) return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        if (_chiffrement.value != EtatChiffrement.PRET) {
            return Resultat.Echec(contexte.getString(R.string.internet_liaison_donner_pas_pret), "pas_pret")
        }
        return try {
            val e = ouvrirEspace() ?: return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
            withContext(Dispatchers.IO) { e.liaison.donner(contenuQr, etape) }
            Journal.event("internet_liaison_donneur", "ok")
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Journal.event("internet_liaison_donneur", e.javaClass.simpleName)
            echec(e)
        }
    }

    /** Accueil d'un compte ouvert par numéro : son nom et son nom d'utilisateur (celui qui sert à le trouver). */
    suspend fun choisirNom(nom: String, pseudo: String): Resultat {
        val nomPropre = nom.trim()
        val pseudoPropre = pseudo.trim().removePrefix("@").lowercase()
        if (nomPropre.isEmpty()) return Resultat.Echec(contexte.getString(R.string.internet_nom_invalide), "nom_invalide")
        // Même règle que le serveur : on ne lui envoie que ce qu'il peut accepter.
        if (!rechercheValide("@$pseudoPropre")) return Resultat.Echec(contexte.getString(R.string.internet_pseudo_invalide), "pseudo_invalide")
        if (!connecte()) return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        return try {
            val moi = session.connecte { reseau.api.majProfil(MajProfil(nomPropre, pseudoPropre)) }.getOrThrow()
            ranger(moi)
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            echec(e)
        }
    }

    /**
     * Ferme la session : le serveur l'oublie, les notifications sont
     * retirées, le temps réel s'arrête. Les discussions restent sur
     * l'appareil, comme dans UniChat.
     */
    /** Vrai si l'utilisateur a choisi la messagerie Internet sans numéro (téléphone sans SIM, compte Google). */
    fun sansNumero(): Boolean = runCatching { prefs.getBoolean(CLE_SANS_NUMERO, false) }.getOrDefault(false)

    /**
     * Téléphone sans carte SIM : la messagerie Internet marche avec le seul
     * compte Google. Les contacts qui utilisent Finday restent joignables ;
     * eux ne trouvent pas ce compte par un numéro, mais voient ses messages
     * sous son nom.
     */
    fun continuerSansNumero() {
        val e = _etat.value as? EtatCompte.NumeroRequis ?: return
        prefs.edit().putBoolean(CLE_SANS_NUMERO, true).apply()
        _etat.value = if (prefs.getBoolean(CLE_NOM_REQUIS, false)) EtatCompte.NomRequis(e.utilisateurId, "") else EtatCompte.Connecte(e.utilisateurId, "", e.nom)
    }

    /** Revenir à l'ajout d'un numéro depuis un compte utilisé sans numéro. */
    fun demanderNumero() {
        val e = _etat.value as? EtatCompte.Connecte ?: return
        prefs.edit().putBoolean(CLE_SANS_NUMERO, false).apply()
        _etat.value = EtatCompte.NumeroRequis(e.utilisateurId, e.nom)
    }

    /**
     * Immédiate, avec ou sans réseau : l'appareil oublie la session d'abord, le serveur
     * est prévenu ensuite (copies, jeton de réveil, session), sans que l'écran l'attende.
     */
    fun deconnecter() {
        prefs.edit().remove(CLE_SANS_NUMERO).putBoolean(CLE_NOTIFICATIONS, false).apply()
        runCatching { aLaDeconnexion?.invoke() }
        // Coupé avant tout : une session rouverte entre-temps réactive ses notifications elle-même.
        val messagerie = runCatching { FirebaseMessaging.getInstance() }.getOrNull()
        runCatching { messagerie?.isAutoInitEnabled = false }
        val autorisation = session.fermer()
        Journal.event("internet_deconnexion", "")
        scope.launch { prevenirApresDeconnexion(messagerie, autorisation) }
    }

    /** Hors connexion, chaque étape échoue ou expire sans conséquence : la session serveur expire d'elle-même. */
    private suspend fun prevenirApresDeconnexion(messagerie: FirebaseMessaging?, autorisation: String?) {
        withTimeoutOrNull(DELAI_FIN_SESSION_MS) {
            runCatching { messagerie?.unsubscribeFromTopic(SUJET_ANNONCES)?.attendre() }
            if (autorisation != null) {
                runCatching { apresDeconnexion?.invoke(autorisation) }
                val jeton = runCatching { messagerie?.token?.attendre() }.getOrNull()
                if (jeton != null) appel { reseau.api.retirerJetonFcmAvec(autorisation, JetonFcm(jeton)) }
                session.prevenirServeur(autorisation)
            }
            // Le jeton de réveil n'est détruit qu'après avoir été retiré du serveur, qui le désigne par sa valeur.
            if (!connecte()) runCatching { messagerie?.deleteToken()?.attendre() }
        }
    }

    /** Appel direct, sans le jeton du coffre : réservé aux requêtes qui portent leur propre autorisation. */
    suspend fun <T> apiDirecte(bloc: suspend UniChatApi.() -> T): Result<T> = appel { reseau.api.bloc() }

    /** Nom d'utilisateur du compte, retenu à la dernière lecture du profil (vide s'il n'est pas encore choisi). */
    fun pseudo(): String = runCatching { prefs.getString(CLE_PSEUDO, "").orEmpty() }.getOrDefault("")

    /**
     * Supprime le compte sur le serveur (messages relayés, contacts, groupes, copies web, appareils),
     * puis tout ce qu'il laisse sur ce téléphone : session, base des discussions, clés, préférences.
     * Le serveur exige la recopie du nom d'utilisateur (route DELETE /api/moi) ; il refuse tant que
     * le nom ne correspond pas, et rien n'est alors effacé ici. Irréversible.
     */
    suspend fun supprimerCompte(confirmation: String): Resultat {
        if (!connecte()) return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        val id = moiId()
        try {
            session.connecte { reseau.api.supprimerCompte(SuppressionCompte(confirmation.trim().lowercase())) }.getOrThrow()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Journal.event("internet_compte", "suppression refusee : " + e.javaClass.simpleName)
            return echec(e)
        }
        // Le compte n'existe plus : seul Firebase, local, reste à couper (le serveur a déjà oublié le jeton).
        prefs.edit().putBoolean(CLE_NOTIFICATIONS, false).apply()
        runCatching {
            val messagerie = FirebaseMessaging.getInstance()
            runCatching { messagerie.unsubscribeFromTopic(SUJET_ANNONCES).attendre() }
            runCatching { messagerie.deleteToken().attendre() }
            messagerie.isAutoInitEnabled = false
        }
        val ouvert = espace.value
        // Fermeture de la session d'abord : le temps réel s'arrête et plus rien n'écrit dans la base.
        session.oublier("compte_supprime")
        ouvert?.base?.close()
        if (id != null) {
            withContext(Dispatchers.IO) {
                // Base effacée et compte retiré de la liste des comptes gardés : rien ne reste de lui sur le téléphone.
                archives.effacer(id)
                File(contexte.filesDir, "trousseau/$id").deleteRecursively()
            }
        }
        // Les associations nomment des contacts du répertoire : elles ne survivent pas au compte.
        _associations.value = emptyMap()
        runCatching { prefsAssociations.edit().clear().apply() }
        recomposer()
        Journal.event("internet_compte", "supprime")
        return Resultat.Reussi
    }

    // --- Découverte des contacts ---------------------------------------------------------

    /**
     * Qui, parmi ces numéros, a un compte. Le serveur ne reçoit jamais les
     * numéros ni leurs empreintes entières : seulement les 6 premiers
     * caractères de chaque SHA-256, par paquets de 2 000 au plus ; la
     * correspondance exacte se fait ici. Le résultat est gardé : au plus un
     * rafraîchissement complet par jour, et les numéros jamais interrogés
     * sont les seuls demandés entre deux rafraîchissements.
     * La clé de la map est le numéro normalisé (+2613XXXXXXXX).
     */
    suspend fun decouvrir(numeros: Collection<String>, forcer: Boolean = false): Map<String, ContactInternet> = verrouDecouverte.withLock {
        val parEmpreinte = HashMap<String, String>()
        for (brut in numeros) {
            val numero = normaliserTelephone(brut) ?: continue
            parEmpreinte[empreinte(numero)] = numero
        }
        if (parEmpreinte.isEmpty()) return@withLock emptyMap()

        val cache = lireCacheDecouverte()
        val maintenant = System.currentTimeMillis()
        // Six heures : un correspondant qui vient d'activer la messagerie Internet doit vite
        // devenir joignable, surtout s'il n'a plus de forfait SMS. [forcer] : un compte
        // inconnu vient d'écrire, il est peut-être parmi les numéros déjà interrogés.
        val perime = forcer || maintenant - cache.le >= RAFRAICHISSEMENT_DECOUVERTE
        val aInterroger = if (perime) parEmpreinte.keys else parEmpreinte.keys - cache.interroges
        val numerosVoulus = parEmpreinte.values.toSet()

        if (aInterroger.isEmpty() || !connecte()) return@withLock cache.trouves.filterKeys { it in numerosVoulus }

        val trouves = HashMap<String, ContactInternet>()
        try {
            for (paquet in aInterroger.map { it.take(LONGUEUR_PREFIXE) }.distinct().chunked(PREFIXES_PAR_PAQUET)) {
                val reponse = session.connecte { reseau.api.decouvrir(DemandeDecouverte(paquet)) }.getOrThrow()
                for (t in reponse.trouves) {
                    // Le serveur renvoie tous les comptes qui partagent le préfixe : seule l'égalité complète compte.
                    val numero = parEmpreinte[t.empreinte] ?: continue
                    trouves[numero] = ContactInternet(t.carte.id, t.carte.nom, t.carte.pseudo, numero)
                    retenirPersonne(t.carte)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Hors connexion ou limite atteinte : on garde ce que l'on savait.
            Journal.event("internet_decouverte", e.javaClass.simpleName)
            return@withLock cache.trouves.filterKeys { it in numerosVoulus }
        }

        val suivant = if (perime) {
            CacheDecouverte(maintenant, parEmpreinte.keys.toSet(), trouves)
        } else {
            CacheDecouverte(cache.le, cache.interroges + aInterroger, cache.trouves + trouves)
        }
        ecrireCacheDecouverte(suivant)
        suivant.trouves.filterKeys { it in numerosVoulus }
    }

    private fun empreinte(numero: String): String = versHex(empreinteSha256(texteVersOctets(numero)))

    private fun lireCacheDecouverte(): CacheDecouverte = runCatching {
        prefs.getString(CLE_DECOUVERTE, null)?.let { JsonUniChat.decodeFromString(CacheDecouverte.serializer(), it) }
    }.getOrNull() ?: CacheDecouverte()

    private fun ecrireCacheDecouverte(c: CacheDecouverte) {
        _contacts.value = c.trouves
        recomposer()
        prefs.edit().putString(CLE_DECOUVERTE, JsonUniChat.encodeToString(CacheDecouverte.serializer(), c)).apply()
    }

    /** Le nom de la personne trouvée est rangé tout de suite : la discussion l'affichera sans autre appel. */
    private fun retenirPersonne(carte: CarteProfil) {
        espace.value?.annuaire?.retenir(carte)
    }

    // --- Recherche d'un compte et associations --------------------------------------------

    /**
     * Cherche un compte par adresse e-mail ou nom d'utilisateur (api/recherche),
     * pour écrire à quelqu'un qui n'a pas de numéro. Rien n'est journalisé de la
     * saisie : ni adresse ni nom d'utilisateur. Moi-même n'apparais jamais dans le résultat.
     */
    suspend fun chercherComptes(saisie: String): ResultatCherche {
        val type = typeRecherche(saisie)
        if (type == null || type == TypeRecherche.TELEPHONE) return ResultatCherche.Echec(contexte.getString(R.string.internet_recherche_invalide))
        if (!connecte() || !_messagerieAutorisee.value) return ResultatCherche.Echec(contexte.getString(R.string.internet_non_connecte))
        return try {
            val reponse = session.connecte { reseau.api.recherche(saisie.trim()) }.getOrThrow()
            val moi = moiId()
            val cartes = reponse.resultats.filter { !it.estSoi && it.id != moi }
            // Leur nom est rangé tout de suite : la discussion l'affiche sans autre appel.
            val e = ouvrirEspace()
            cartes.forEach { e?.annuaire?.retenir(it) }
            ResultatCherche.Trouves(cartes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Journal.event("internet_recherche", e.javaClass.simpleName)
            ResultatCherche.Echec(messageErreur(contexte, e))
        }
    }

    /** Règle « Trouvable par mon adresse e-mail » (PATCH api/moi) ; la valeur affichée ne change qu'une fois le serveur d'accord. */
    suspend fun reglerTrouvableParEmail(trouvable: Boolean): Resultat {
        if (!connecte()) return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        return try {
            val moi = session.connecte { reseau.api.majTrouvableParEmail(MajTrouvableParEmail(trouvable)) }.getOrThrow()
            ranger(moi)
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            echec(e)
        }
    }

    /** Rattache le compte au contact du répertoire ; sans numéro utilisable, rien n'est enregistré et le résultat est faux. */
    fun associer(compteId: String, contactId: Long, nom: String, numeros: Collection<String>): Boolean {
        val suivantes = Associations.associer(_associations.value, compteId, contactId, nom, numeros)
        if (suivantes == _associations.value) return false
        enregistrerAssociations(suivantes)
        return true
    }

    fun dissocier(compteId: String) {
        enregistrerAssociations(Associations.dissocier(_associations.value, compteId))
    }

    private fun enregistrerAssociations(suivantes: Map<String, AssociationContact>) {
        _associations.value = suivantes
        runCatching { prefsAssociations.edit().putString(CLE_ASSOCIATIONS, Associations.ecrire(suivantes)).apply() }
        recomposer()
    }

    // --- Messages -------------------------------------------------------------------------

    private fun moiId(): String? = when (val e = _etat.value) {
        is EtatCompte.Connecte -> e.utilisateurId
        is EtatCompte.NomRequis -> e.utilisateurId
        is EtatCompte.NumeroRequis -> e.utilisateurId
        is EtatCompte.NumeroEnVerification -> e.utilisateurId
        else -> null
    }

    /** Les messages d'une discussion à deux, du plus récent au plus ancien, déjà déchiffrés (le chiffrement se fait à la réception). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun messages(utilisateurId: String): Flow<List<MessageInternet>> =
        espace.flatMapLatest { e ->
            if (e == null) {
                flowOf(emptyList<MessageInternet>())
            } else {
                val conversation = conversationDirecte(e.moi, utilisateurId)
                e.base.version.map {
                    e.base.messages(conversation).asReversed().mapNotNull { m -> versMessage(m, e.moi) }
                }
            }
        }.flowOn(Dispatchers.IO)

    /** Les discussions à deux, la plus récente en haut. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun conversations(): Flow<List<ConversationInternet>> =
        espace.flatMapLatest { e ->
            if (e == null) {
                flowOf(emptyList<ConversationInternet>())
            } else {
                e.base.version.map { lireConversations(e) }
            }
        }.flowOn(Dispatchers.IO)

    private fun lireConversations(e: EspaceCompte): List<ConversationInternet> {
        val inconnus = mutableListOf<String>()
        val liste = e.base.discussions(e.moi).mapNotNull { d ->
            // Les groupes ont leur propre lecture (conversationsGroupes) ; une discussion effacée n'a plus d'aperçu.
            if (!d.conversation.startsWith("d:") || d.dernier.texte("id").isEmpty()) return@mapNotNull null
            val parties = d.conversation.split(":")
            val autre = if (parties.getOrNull(1) == e.moi) parties.getOrNull(2) else parties.getOrNull(1)
            if (autre == null) return@mapNotNull null
            val nom = e.annuaire.nomPersonne(autre)
            if (nom == null) inconnus += autre
            val dernier = versMessage(d.dernier, e.moi)
            ConversationInternet(
                utilisateurId = autre,
                nom = nom ?: "",
                dernierTexte = dernier?.texte ?: "",
                date = d.dernier.entier("le") ?: 0L,
                nonLus = d.nonLus,
                dernierSortant = d.dernier.texte("de") == e.moi,
                dernierEnEchec = dernier?.let { it.sortant && it.etat == EtatMessageInternet.ECHEC } == true,
                epinglee = d.epinglee,
                archivee = d.archivee,
                muette = d.muette,
            )
        }
        // Le nom d'une personne jamais vue est demandé au serveur ; l'écriture dans la base relance la lecture.
        if (inconnus.isNotEmpty()) scope.launch { runCatching { e.annuaire.completer(inconnus) } }
        return liste
    }

    private fun versMessage(m: JsonObject, moi: String): MessageInternet? = messageInternetDepuisJson(m, moi)

    /**
     * Écrit un message texte. Il est rangé « en attente » tout de suite,
     * chiffré pour chaque appareil du destinataire, puis confirmé par le
     * serveur ; hors connexion il part au retour de celle-ci. Faux si rien
     * n'a pu être mis en file : texte vide, pas de session, ou clés de
     * l'appareil indisponibles (jamais d'envoi en clair).
     */
    suspend fun envoyer(utilisateurId: String, texte: String, citation: CitationInternet? = null): Boolean {
        if (texte.isBlank() || !connecte() || !_messagerieAutorisee.value) return false
        val e = ouvrirEspace() ?: return false
        if (_chiffrement.value != EtatChiffrement.PRET) return false
        e.messagerie.envoyer(conversationDirecte(e.moi, utilisateurId), texte, citation?.versJson())
        return true
    }

    /**
     * Branché par le moteur d'appel : reçoit la signalisation des appels
     * (compte de l'appelant, date serveur, message). Jamais rangée en base.
     */
    @Volatile
    var surMessageAppel: ((String, Long, com.finday.app.appels.MessageAppel) -> Unit)? = null

    /** Faux tant que la messagerie temps réel n'est pas connectée : la signalisation ne part pas hors ligne. */
    suspend fun envoyerAppel(utilisateurId: String, message: com.finday.app.appels.MessageAppel): Boolean {
        if (!connecte() || !_messagerieAutorisee.value) return false
        val e = ouvrirEspace() ?: return false
        if (_chiffrement.value != EtatChiffrement.PRET) return false
        // Seule l'offre réveille les téléphones fermés (lot 2) : l'indice n'est jamais ajouté aux autres messages.
        // Une renégociation (redémarrage ICE) ne réveille personne : l'appel est déjà établi.
        val urgence = if (message.phase == com.finday.app.appels.PhaseAppel.OFFRE && !message.relance) com.finday.app.appels.URGENCE_APPEL else null
        // Une action ne part que sur une connexion ouverte : si elle ne l'est pas encore (début
        // d'appel, réveil par Firebase), on l'ouvre et on attend qu'elle soit prête.
        if (e.messagerie.connexion.value != com.finday.app.unichat.donnees.EtatConnexion.CONNECTE) {
            e.messagerie.demarrer()
            kotlinx.coroutines.withTimeoutOrNull(DELAI_CONNEXION_APPEL) {
                e.messagerie.connexion.first { it == com.finday.app.unichat.donnees.EtatConnexion.CONNECTE }
            } ?: Journal.event("appel_internet", "connexion_absente")
        }
        return e.messagerie.envoyerAppel(conversationDirecte(e.moi, utilisateurId), message.versJson(), urgence)
    }

    /** Serveurs ICE du serveur UniChat ; null si la route échoue (l'appelant choisit alors son repli). */
    suspend fun serveursIceAppel(): com.finday.app.appels.ReponseIce? = api { serveursIce() }.getOrNull()

    /** Compte du téléphone, pour distinguer mes autres appareils ; null hors session. */
    fun monId(): String? = espace.value?.moi

    /** À appeler quand la discussion est lue à l'écran : les non-lus retombent et l'auteur est prévenu. */
    fun marquerLu(utilisateurId: String) {
        val e = espace.value ?: return
        e.messagerie.marquerLu(conversationDirecte(e.moi, utilisateurId))
    }

    /**
     * Qui est en train d'écrire dans la discussion (signal reçu en temps réel, qui s'éteint seul) :
     * null si personne, le prénom de l'auteur dans un groupe, une chaîne vide dans une discussion à deux.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun ecriture(utilisateurId: String?, groupeId: String?): Flow<String?> =
        espace.flatMapLatest { e ->
            val conversation = e?.let { conversationDe(it, utilisateurId, groupeId) }
            if (e == null || conversation == null) {
                flowOf(null)
            } else {
                e.messagerie.ecrit.map { qui ->
                    qui[conversation]?.takeIf { it != e.moi }?.let { auteur ->
                        if (groupeId == null) "" else e.annuaire.nomPersonne(auteur)?.substringBefore(' ').orEmpty()
                    }
                }
            }
        }.distinctUntilChanged()

    /**
     * Réponse directe depuis une notification. Finday n'est pas forcément ouvert : le message
     * est rangé « en attente », puis une connexion brève le fait partir et attend la confirmation
     * du serveur (comme [synchroniser], sans WebSocket longue). Faux si rien n'a pu être mis en file.
     */
    suspend fun repondreEnArrierePlan(utilisateurId: String?, groupeId: String?, texte: String): Boolean = verrouSynchro.withLock {
        val mis = if (groupeId != null) envoyerGroupe(groupeId, texte) else utilisateurId?.let { envoyer(it, texte) } ?: false
        val e = espace.value
        if (!mis || e == null) return@withLock mis
        if (!premierPlan) {
            // L'écriture du message dans la base est asynchrone : on la laisse se faire avant d'ouvrir la connexion.
            delay(DELAI_RANGEMENT)
            e.messagerie.demarrer()
            try {
                withTimeoutOrNull(DELAI_CONNEXION_BREVE) {
                    e.messagerie.connexion.first { it == EtatConnexion.CONNECTE }
                    while (e.base.enAttente(e.moi).isNotEmpty()) delay(200)
                }
            } finally {
                fermerConnexionBreve(e)
            }
        }
        true
    }

    /** « Marquer comme lu » depuis une notification : la lecture est rangée, puis l'auteur en est prévenu par une connexion brève. */
    suspend fun lireEnArrierePlan(utilisateurId: String?, groupeId: String?) = verrouSynchro.withLock {
        val e = ouvrirEspace() ?: return@withLock
        val conversation = conversationDe(e, utilisateurId, groupeId) ?: return@withLock
        if (premierPlan) {
            e.messagerie.marquerLu(conversation)
            return@withLock
        }
        e.messagerie.demarrer()
        try {
            withTimeoutOrNull(DELAI_CONNEXION_BREVE) { e.messagerie.connexion.first { it == EtatConnexion.CONNECTE } }
            e.messagerie.marquerLu(conversation)
            delay(DELAI_RANGEMENT)
        } finally {
            fermerConnexionBreve(e)
        }
    }

    /**
     * Fin d'une connexion brève ouverte pour une action de notification. Elle reste ouverte si
     * Finday est revenue au premier plan entre-temps, ou si un appel Internet en a besoin : la
     * refermer couperait le temps réel de l'écran, ou la signalisation de l'appel en cours.
     */
    private fun fermerConnexionBreve(e: EspaceCompte) {
        if (!premierPlan && maintiensAppel.get() == 0) e.messagerie.arreter()
    }

    // --- Données sur le téléphone : recherche, suppression, sourdine, sauvegarde -------------

    /** Identifiant de la discussion d'un correspondant (direct) ou d'un groupe, selon lequel des deux est donné. */
    private fun conversationDe(e: EspaceCompte, utilisateurId: String?, groupeId: String?): String? =
        groupeId?.let { "g:$it" } ?: utilisateurId?.let { conversationDirecte(e.moi, it) }

    /**
     * Messages Internet dont le texte contient [requete] (recherche globale). La
     * base est sur le téléphone : aucune requête réseau.
     */
    suspend fun rechercherMessages(requete: String, limite: Int = 40): List<ResultatRecherche> = withContext(Dispatchers.IO) {
        val anciens = runCatching { archives.rechercher(archives.anciens(espace.value?.moi), requete, limite) }.getOrDefault(emptyList())
        (rechercherDansCompteOuvert(requete, limite) + anciens).sortedByDescending { it.message.date }.take(limite)
    }

    private fun rechercherDansCompteOuvert(requete: String, limite: Int): List<ResultatRecherche> {
        val e = espace.value ?: return emptyList()
        return e.base.rechercher(requete, limite).mapNotNull { m ->
            val message = versMessage(m, e.moi) ?: return@mapNotNull null
            val conversation = m.texte("conversation")
            when {
                conversation.startsWith("g:") -> {
                    val id = conversation.removePrefix("g:")
                    val nom = if (message.sortant) "" else e.annuaire.nomPersonne(message.de).orEmpty()
                    ResultatRecherche(message.copy(auteur = nom), null, id, e.annuaire.nomGroupe(id).orEmpty())
                }
                conversation.startsWith("d:") -> {
                    val parties = conversation.split(":")
                    val autre = (if (parties.getOrNull(1) == e.moi) parties.getOrNull(2) else parties.getOrNull(1)) ?: return@mapNotNull null
                    ResultatRecherche(message, autre, null, e.annuaire.nomPersonne(autre).orEmpty())
                }
                else -> null
            }
        }
    }

    /** Numéros du répertoire qui mènent à ce compte (un contact peut en avoir deux : double SIM), tels que la découverte les a trouvés. */
    fun numerosDe(utilisateurId: String): List<String> =
        _joignables.value.filterValues { it.utilisateurId == utilisateurId }.keys.sorted()

    private fun CitationInternet.versJson(): JsonObject = buildJsonObject {
        put("id", id)
        put("de", de)
        put("extrait", extrait)
    }

    /** Nom d'un compte déjà connu de l'annuaire local (null sinon) : auteur d'une citation. */
    fun nomConnu(compteId: String): String? = espace.value?.annuaire?.nomPersonne(compteId)

    /** Réagir à un message, ou retirer sa réaction avec null. Faux si l'action n'a pas pu partir (hors connexion). */
    suspend fun reagir(messageId: String, code: String?): Boolean = espace.value?.messagerie?.reagir(messageId, code) ?: false

    /** Remplace le texte d'un de mes messages, dans le délai de modification. */
    suspend fun modifierMessage(messageId: String, texte: String): Boolean =
        espace.value?.messagerie?.modifierTexte(messageId, texte) ?: false

    /** Supprime un de mes messages chez tout le monde ; faux hors connexion, le message reste alors visible. */
    suspend fun supprimerPourTous(messageId: String): Boolean = espace.value?.messagerie?.supprimerPourTous(messageId) ?: false

    /** Signale « en train d'écrire » au correspondant ou au groupe (la couche d'envoi limite la fréquence). */
    fun signalerEcriture(utilisateurId: String?, groupeId: String?) {
        val e = espace.value ?: return
        conversationDe(e, utilisateurId, groupeId)?.let { e.messagerie.signalerEcriture(it) }
    }

    /** Supprime un message de ce téléphone seulement : le correspondant le garde. */
    fun supprimerMessage(messageId: String) {
        espace.value?.messagerie?.supprimerPourMoi(messageId)
        // Le message peut venir d'un compte gardé : sa base se lit ici, elle se vide ici.
        val ouvert = espace.value?.moi
        scope.launch(Dispatchers.IO) { runCatching { archives.supprimerMessage(archives.anciens(ouvert), messageId) } }
    }

    /**
     * Supprime une discussion (à deux ou de groupe) de ce téléphone : ses messages
     * quittent la base locale, rien n'est transmis aux autres appareils ni au
     * correspondant. Elle revient avec le prochain message reçu.
     */
    fun supprimerConversation(utilisateurId: String?, groupeId: String?) {
        val e = espace.value
        if (e != null) {
            conversationDe(e, utilisateurId, groupeId)?.let {
                oublierEpingleEtArchive(e, it)
                e.base.supprimerConversationLocale(it)
            }
        }
        // La conversation fusionnée montre aussi celles des comptes gardés : elles partent avec elle.
        val ouvert = e?.moi
        scope.launch(Dispatchers.IO) { runCatching { archives.supprimerConversation(archives.anciens(ouvert), utilisateurId, groupeId) } }
    }

    /**
     * Une conversation vidée ne garde ni épingle ni archive : elle repart de zéro si un message arrive.
     * Appliqué ici seulement (pas transmis) : vider une discussion sur ce téléphone n'en vide pas les autres.
     */
    private fun oublierEpingleEtArchive(e: EspaceCompte, conversation: String) {
        e.base.appliquerPreference(conversation, buildJsonObject { put("epingle", false); put("archive", false) })
    }

    /** Sourdine de la discussion, suivie dans la base (réglage partagé avec mes autres appareils, comme sur le web). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun notificationsCoupees(utilisateurId: String?, groupeId: String?): Flow<Boolean> =
        espace.flatMapLatest { e ->
            val conversation = e?.let { conversationDe(it, utilisateurId, groupeId) }
            if (e == null || conversation == null) flowOf(false) else e.base.version.map { e.base.muette(conversation) }
        }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /** Coupe ou rétablit les notifications d'une discussion. Sans échéance : la sourdine dure jusqu'à ce qu'on la lève. */
    fun couperNotifications(utilisateurId: String?, groupeId: String?, couper: Boolean) {
        val e = espace.value ?: return
        val conversation = conversationDe(e, utilisateurId, groupeId) ?: return
        e.messagerie.regler(conversation, buildJsonObject {
            put("muetJusqua", if (couper) SOURDINE_SANS_FIN else 0L)
        })
    }

    /**
     * Messages du compte à mettre dans une sauvegarde : l'identifiant du compte (une
     * sauvegarde ne se restaure que dans le compte qui l'a écrite) et ses messages.
     * Null si aucun compte n'est connecté.
     */
    suspend fun messagesPourSauvegarde(): Pair<String, List<JsonObject>>? = withContext(Dispatchers.IO) {
        val id = moiId() ?: return@withContext null
        val vivante = espace.value?.takeIf { it.moi == id }?.base
        if (vivante != null) return@withContext id to vivante.messagesASauvegarder()
        // Espace pas encore ouvert (ni réseau ni clés requis pour relire) : lecture directe, sans créer de base vide.
        if (!contexte.getDatabasePath("unichat-$id.db").exists()) return@withContext id to emptyList()
        val base = Base(contexte, id)
        try {
            id to base.messagesASauvegarder()
        } finally {
            base.close()
        }
    }

    /**
     * Range les messages d'une sauvegarde dans la base de [compte], même si ce compte
     * n'est pas (ou pas encore) connecté ici : ils apparaîtront à la connexion. Rend
     * (ajoutés, déjà présents).
     */
    suspend fun restaurerMessages(compte: String, messages: List<JsonObject>, remplacer: Boolean): Pair<Int, Int> =
        withContext(Dispatchers.IO) {
            val vivante = espace.value?.takeIf { it.moi == compte }?.base
            if (vivante != null) return@withContext vivante.restaurerMessages(messages, remplacer)
            val base = Base(contexte, compte)
            try {
                base.restaurerMessages(messages, remplacer).also { archives.rafraichir() }
            } finally {
                base.close()
            }
        }

    /** Messages des comptes gardés (hors compte ouvert) pour la sauvegarde : une entrée par compte, son identifiant et ses messages. */
    suspend fun messagesAnciensPourSauvegarde(): List<Pair<String, List<JsonObject>>> = withContext(Dispatchers.IO) {
        runCatching { archives.pourSauvegarde(archives.anciens(moiId())) }.getOrDefault(emptyList())
    }

    /** Compte Internet connecté (identifiant), pour dire à une sauvegarde à qui elle appartient. */
    fun compteConnecte(): String? = moiId()

    // --- Discussions gardées (comptes déconnectés ou anciens), en lecture seule -------------------

    /**
     * Lit les comptes gardés à chaque changement du compte ouvert ou des archives. Le compte ouvert
     * n'en fait pas partie : ses discussions sont lues en direct. Hors réseau, sans clés.
     */
    private fun <T> lireArchives(defaut: T, bloc: (List<CompteConnu>) -> T): Flow<T> =
        combine(espace, archives.version) { e, _ -> e?.moi }
            .map { ouvert -> runCatching { bloc(archives.anciens(ouvert)) }.getOrDefault(defaut) }
            .flowOn(Dispatchers.IO)

    /** Discussions à deux et groupes des comptes gardés ; jamais de non-lus, d'épingle ni de sourdine (lecture seule). */
    fun conversationsArchivees(): Flow<Pair<List<ConversationInternet>, List<ConversationGroupe>>> =
        lireArchives(Pair(emptyList(), emptyList())) { archives.discussions(it) }

    /** Messages échangés avec ce correspondant par les comptes gardés, du plus récent au plus ancien. */
    fun messagesArchives(utilisateurId: String): Flow<List<MessageInternet>> =
        lireArchives(emptyList()) { archives.messagesDirects(it, utilisateurId) }

    fun messagesGroupeArchives(groupeId: String): Flow<List<MessageInternet>> =
        lireArchives(emptyList()) { archives.messagesGroupe(it, groupeId) }

    /** Nombre de discussions que gardent les comptes qui ne sont pas ouverts (réglage « Discussions d'anciens comptes »). */
    fun nombreDiscussionsArchivees(): Flow<Int> = conversationsArchivees().map { (d, g) -> d.size + g.size }

    /** Efface du téléphone les discussions des comptes qui ne sont pas ouverts. Irréversible ; le compte ouvert n'est pas touché. */
    suspend fun effacerDiscussionsArchivees() = withContext(Dispatchers.IO) {
        val ouvert = espace.value?.moi
        archives.anciens(ouvert).forEach { archives.effacer(it.id) }
    }

    // --- Groupes ---------------------------------------------------------------------------

    /** Les discussions de groupe du compte, la plus récente en haut. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun conversationsGroupes(): Flow<List<ConversationGroupe>> =
        espace.flatMapLatest { e ->
            if (e == null) {
                flowOf(emptyList<ConversationGroupe>())
            } else {
                e.base.version.map { lireGroupes(e) }
            }
        }.flowOn(Dispatchers.IO)

    private fun lireGroupes(e: EspaceCompte): List<ConversationGroupe> {
        val inconnus = mutableListOf<String>()
        val liste = e.base.discussions(e.moi).mapNotNull { d ->
            if (!d.conversation.startsWith("g:") || d.dernier.texte("id").isEmpty()) return@mapNotNull null
            val id = d.conversation.removePrefix("g:")
            val dernier = versMessage(d.dernier, e.moi)
            val apercu = when {
                // Création, ajout, départ : un événement n'a pas de texte, on dit seulement qu'il y a eu de l'activité.
                dernier == null -> contexte.getString(R.string.internet_groupe_evenement)
                dernier.sortant || dernier.texte.isEmpty() -> dernier.texte
                else -> {
                    val prenom = e.annuaire.nomPersonne(dernier.de)?.substringBefore(' ')
                    if (prenom == null) inconnus += dernier.de
                    if (prenom.isNullOrEmpty()) dernier.texte else "$prenom : ${dernier.texte}"
                }
            }
            ConversationGroupe(
                id = id,
                nom = e.annuaire.nomGroupe(id) ?: "",
                dernierTexte = apercu,
                date = d.dernier.entier("le") ?: 0L,
                nonLus = d.nonLus,
                epinglee = d.epinglee,
                archivee = d.archivee,
                muette = d.muette,
            )
        }
        if (inconnus.isNotEmpty()) scope.launch { runCatching { e.annuaire.completer(inconnus) } }
        return liste
    }

    /** Nom d'un groupe, suivi dans la base (null tant qu'il n'est pas connu). */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun nomGroupe(groupeId: String): Flow<String?> =
        espace.flatMapLatest { e ->
            if (e == null) {
                lireArchives(null) { anciens -> archives.nomGroupe(anciens, groupeId) }
            } else {
                e.base.version.map { e.annuaire.nomGroupe(groupeId) ?: archives.nomGroupe(archives.anciens(e.moi), groupeId) }
            }
        }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /**
     * Les messages d'un groupe, du plus récent au plus ancien. Les messages
     * reçus portent le nom de leur auteur ; un nom encore inconnu est demandé
     * au serveur, et l'écriture dans la base relance la lecture.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun messagesGroupe(groupeId: String): Flow<List<MessageInternet>> =
        espace.flatMapLatest { e ->
            if (e == null) {
                flowOf(emptyList<MessageInternet>())
            } else {
                e.base.version.map {
                    val inconnus = mutableSetOf<String>()
                    val liste = e.base.messages("g:$groupeId").asReversed().mapNotNull { m ->
                        val message = versMessage(m, e.moi) ?: return@mapNotNull null
                        if (message.sortant) return@mapNotNull message
                        val nom = e.annuaire.nomPersonne(message.de)
                        if (nom == null) inconnus += message.de
                        message.copy(auteur = nom ?: "")
                    }
                    if (inconnus.isNotEmpty()) scope.launch { runCatching { e.annuaire.completer(inconnus) } }
                    liste
                }
            }
        }.flowOn(Dispatchers.IO)

    /** Écrit dans un groupe : chiffré pour chaque appareil de chaque membre, même file d'envoi qu'une discussion à deux. */
    suspend fun envoyerGroupe(groupeId: String, texte: String, citation: CitationInternet? = null): Boolean {
        if (texte.isBlank() || !connecte() || !_messagerieAutorisee.value) return false
        val e = ouvrirEspace() ?: return false
        if (_chiffrement.value != EtatChiffrement.PRET) return false
        e.messagerie.envoyer("g:$groupeId", texte, citation?.versJson())
        return true
    }

    /** Un message en échec repart tel quel (même identifiant) : pas de doublon dans la discussion. */
    fun reessayer(messageId: String): Boolean {
        val e = espace.value ?: return false
        e.messagerie.reessayer(messageId)
        return true
    }

    fun marquerLuGroupe(groupeId: String) {
        val e = espace.value ?: return
        e.messagerie.marquerLu("g:$groupeId")
    }

    /**
     * Crée un groupe avec ces comptes. Le serveur n'admet que mes contacts :
     * chaque compte est d'abord ajouté à ma liste de contacts du serveur
     * (sans effet s'il y est déjà), puis le groupe est créé et rangé dans la
     * base, pour s'ouvrir tout de suite avec son nom.
     */
    suspend fun creerGroupe(nom: String, membres: Collection<String>): ResultatGroupe {
        val propre = nom.trim()
        if (propre.isEmpty()) return ResultatGroupe.Echec(contexte.getString(R.string.internet_groupe_nom_requis))
        if (!connecte() || !_messagerieAutorisee.value) return ResultatGroupe.Echec(contexte.getString(R.string.internet_non_connecte))
        val ids = membres.distinct().filter { it != moiId() }
        if (ids.isEmpty()) return ResultatGroupe.Echec(contexte.getString(R.string.internet_groupe_membres_requis))
        // Limite du serveur (LIMITES_GROUPE.membres) : 40 membres, moi compris.
        if (ids.size > MEMBRES_MAX - 1) return ResultatGroupe.Echec(contexte.getString(R.string.internet_groupe_trop_membres, MEMBRES_MAX))
        return try {
            val e = ouvrirEspace() ?: return ResultatGroupe.Echec(contexte.getString(R.string.internet_non_connecte))
            if (_chiffrement.value != EtatChiffrement.PRET) return ResultatGroupe.Echec(contexte.getString(R.string.internet_erreur_reessayer))
            for (id in ids) session.connecte { reseau.api.ajouterContact(AjoutContact(id)) }.getOrThrow()
            val groupe = session.connecte { reseau.api.creerGroupe(CreationGroupe(propre.take(NOM_GROUPE_MAX), ids)) }.getOrThrow()
            e.annuaire.rangerGroupe(groupe)
            Journal.event("internet_groupe", "cree")
            ResultatGroupe.Cree(groupe.texte("id"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Journal.event("internet_groupe", e.javaClass.simpleName)
            ResultatGroupe.Echec(messageErreur(contexte, e))
        }
    }

    // --- Gestion d'un groupe --------------------------------------------------------------

    /** Le groupe tel que le serveur le décrit (membres, rôles), rangé aussi dans la base. */
    suspend fun infosGroupe(groupeId: String): ResultatInfosGroupe = gererGroupe { e ->
        session.connecte { reseau.api.groupe(groupeId) }.getOrThrow().also { e.annuaire.rangerGroupe(it) }
    }

    /** Renomme le groupe : réservé aux administrateurs, le serveur tranche et son message est rendu tel quel. */
    suspend fun renommerGroupe(groupeId: String, nom: String): ResultatInfosGroupe = gererGroupe { e ->
        val propre = nom.trim()
        if (propre.isEmpty()) throw ErreurSaisie(contexte.getString(R.string.internet_groupe_nom_requis))
        session.connecte { reseau.api.majGroupe(groupeId, MajGroupe(propre.take(NOM_GROUPE_MAX))) }.getOrThrow().also { e.annuaire.rangerGroupe(it) }
    }

    /** Ajoute des comptes : le serveur n'admet que mes contacts, chacun est donc d'abord ajouté à ma liste (sans effet s'il y est déjà). */
    suspend fun ajouterMembres(groupeId: String, comptes: Collection<String>): ResultatInfosGroupe = gererGroupe { e ->
        val ids = comptes.distinct().filter { it != moiId() }
        if (ids.isEmpty()) throw ErreurSaisie(contexte.getString(R.string.internet_groupe_membres_requis))
        for (id in ids) session.connecte { reseau.api.ajouterContact(AjoutContact(id)) }.getOrThrow()
        session.connecte { reseau.api.ajouterMembres(groupeId, AjoutMembres(ids)) }.getOrThrow().also { e.annuaire.rangerGroupe(it) }
    }

    /** Retire un membre (administrateur) ; le groupe est relu ensuite, la route ne renvoie rien. */
    suspend fun retirerMembre(groupeId: String, membreId: String): ResultatInfosGroupe = gererGroupe { e ->
        session.connecte { reseau.api.retirerMembre(groupeId, membreId) }.getOrThrow()
        session.connecte { reseau.api.groupe(groupeId) }.getOrThrow().also { e.annuaire.rangerGroupe(it) }
    }

    suspend fun nommerAdmin(groupeId: String, membreId: String): ResultatInfosGroupe = gererGroupe { e ->
        session.connecte { reseau.api.nommerAdmin(groupeId, membreId) }.getOrThrow().also { e.annuaire.rangerGroupe(it) }
    }

    /**
     * Quitte le groupe. Les messages ne seraient plus renvoyés ici : la discussion est aussi
     * retirée de ce téléphone, sans quoi elle resterait en liste sans pouvoir recevoir ni envoyer.
     */
    suspend fun quitterGroupe(groupeId: String): Resultat {
        val moi = moiId() ?: return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        if (!connecte()) return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        return try {
            val e = ouvrirEspace() ?: return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
            session.connecte { reseau.api.retirerMembre(groupeId, moi) }.getOrThrow()
            e.annuaire.quitterGroupe(groupeId)
            oublierEpingleEtArchive(e, "g:$groupeId")
            e.base.supprimerConversationLocale("g:$groupeId")
            Journal.event("internet_groupe", "quitte")
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Journal.event("internet_groupe", e.javaClass.simpleName)
            echec(e)
        }
    }

    private suspend fun gererGroupe(bloc: suspend (EspaceCompte) -> JsonObject): ResultatInfosGroupe {
        if (!connecte() || !_messagerieAutorisee.value) return ResultatInfosGroupe.Echec(contexte.getString(R.string.internet_non_connecte))
        return try {
            val e = ouvrirEspace() ?: return ResultatInfosGroupe.Echec(contexte.getString(R.string.internet_non_connecte))
            ResultatInfosGroupe.Ok(lireInfosGroupe(bloc(e)))
        } catch (e: CancellationException) {
            throw e
        } catch (e: ErreurSaisie) {
            ResultatInfosGroupe.Echec(e.message.orEmpty())
        } catch (e: Exception) {
            Journal.event("internet_groupe", e.javaClass.simpleName)
            ResultatInfosGroupe.Echec(messageErreur(contexte, e))
        }
    }

    // --- Épingle, archive et sourdine ------------------------------------------------------

    /**
     * Applique une préférence à des conversations désignées par leur adresse interne
     * (compte ou groupe). Elle passe par le mécanisme du web (preference, relayé à
     * mes autres appareils) : épingle et archive suivent donc le compte, pas le téléphone.
     */
    private fun reglerCles(cles: Collection<String>, preference: JsonObject) {
        val e = espace.value ?: return
        for (cle in cles) ReglagesInternet.conversationDeCle(cle, e.moi)?.let { e.messagerie.regler(it, preference) }
    }

    fun epingler(cles: Collection<String>, epingler: Boolean) = reglerCles(cles, buildJsonObject { put("epingle", epingler) })

    fun archiver(cles: Collection<String>, archiver: Boolean) = reglerCles(cles, buildJsonObject { put("archive", archiver) })

    /** Sourdine jusqu'à [jusqua] (ms), 0 pour la lever ; Long.MAX_VALUE vaut « sans fin ». */
    fun couper(cles: Collection<String>, jusqua: Long) =
        reglerCles(cles, buildJsonObject { put("muetJusqua", ReglagesInternet.muetJusqua(jusqua)) })

    /**
     * Épingle et archive d'avant la synchronisation entre appareils (gardées dans les
     * préférences de l'application) : reversées une fois dans la base du compte, puis effacées.
     */
    private fun migrerEtatLocal(e: EspaceCompte) {
        val epinglees = prefs.getStringSet(CLE_EPINGLEES, null).orEmpty()
        val archivees = prefs.getStringSet(CLE_ARCHIVEES, null).orEmpty()
        if (!prefs.contains(CLE_EPINGLEES) && !prefs.contains(CLE_ARCHIVEES)) return
        for (cle in epinglees) ReglagesInternet.conversationDeCle(cle, e.moi)?.let { e.messagerie.regler(it, buildJsonObject { put("epingle", true) }) }
        for (cle in archivees) ReglagesInternet.conversationDeCle(cle, e.moi)?.let { e.messagerie.regler(it, buildJsonObject { put("archive", true) }) }
        prefs.edit().remove(CLE_EPINGLEES).remove(CLE_ARCHIVEES).apply()
    }

    // --- Temps réel ---------------------------------------------------------------------

    /**
     * Ouvre le temps réel (WebSocket) tant que Finday est au premier plan.
     * Hors du premier plan on ne garde aucune connexion longue : le système
     * la couperait, et c'est Firebase qui réveille l'application.
     */
    fun demarrer() {
        premierPlan = true
        suivreReseau()
        reprendre()
        if (!connecte()) return
        val ouvert = espace.value
        if (ouvert == null) {
            scope.launch { runCatching { ouvrirEspace() } }
        } else if (verificationDue) {
            // Ouvert par un réveil Firebase sans vérification des clés : elle se fait maintenant, puis le temps réel.
            scope.launch { runCatching { preparerEspace(ouvert) } }
        } else if (_chiffrement.value == EtatChiffrement.PRET) {
            ouvert.messagerie.demarrer()
        } else if (_chiffrement.value == EtatChiffrement.INDISPONIBLE) {
            // L'annuaire n'avait pas répondu : on réessaie à chaque retour au premier plan.
            scope.launch { runCatching { preparerEspace(ouvert) } }
        }
    }

    fun arreter() {
        premierPlan = false
        oublierReseau()
        // Un appel en cours garde la connexion : l'écran d'appel recouvre l'écran principal,
        // qui passe en arrière-plan sans que l'appel doive s'interrompre.
        if (maintiensAppel.get() > 0) return
        espace.value?.messagerie?.arreter()
    }

    /**
     * Branché par le conteneur : une commande du web attend peut-être ce téléphone (FINDAY.md
     * section 15). Doit seulement lancer la lecture ailleurs : appelé depuis la file des trames.
     */
    @Volatile
    var surCommandesWeb: (() -> Unit)? = null

    /**
     * Vérifie tout de suite la connexion temps réel (Messagerie.sonder) : réveil Firebase reçu alors
     * que Finday est ouverte, réseau changé. Une connexion à demi fermée n'attend plus le maintien suivant.
     */
    fun sonder() {
        espace.value?.messagerie?.sonder()
    }

    /** Réseau par défaut suivi tant que Finday est visible ; touché seulement depuis le fil principal (onResume, onStop). */
    private var rappelReseau: ConnectivityManager.NetworkCallback? = null

    /**
     * Wi-Fi perdu, données mobiles reprises, box redémarrée : la socket ouverte sur l'ancien réseau
     * ne reçoit plus rien et rien ne le signale. Chaque réseau disponible fait sonder la connexion ;
     * une reconnexion en attente part aussitôt au lieu d'attendre son délai croissant.
     */
    private fun suivreReseau() {
        if (rappelReseau != null) return
        val cm = contexte.getSystemService(ConnectivityManager::class.java) ?: return
        val rappel = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                runCatching { sonder() }
            }
        }
        if (runCatching { cm.registerDefaultNetworkCallback(rappel) }.isSuccess) rappelReseau = rappel
    }

    private fun oublierReseau() {
        val r = rappelReseau ?: return
        rappelReseau = null
        runCatching { contexte.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(r) }
    }

    /** Appels en cours (sortant ou entrant) qui exigent la connexion temps réel. */
    private val maintiensAppel = java.util.concurrent.atomic.AtomicInteger(0)

    /**
     * Un appel commence : la connexion temps réel s'ouvre et reste ouverte,
     * même si Finday passe en arrière-plan ou a été réveillée par Firebase.
     */
    fun garderConnexionAppel() {
        maintiensAppel.incrementAndGet()
        scope.launch {
            val e = espace.value ?: runCatching { ouvrirEspace() }.getOrNull() ?: return@launch
            e.messagerie.maintenue = true
            if (_chiffrement.value == EtatChiffrement.PRET) e.messagerie.demarrer()
        }
    }

    /** L'appel est fini : la connexion se ferme si Finday n'est plus au premier plan. */
    fun libererConnexionAppel() {
        if (maintiensAppel.decrementAndGet() > 0) return
        maintiensAppel.set(0)
        val e = espace.value ?: return
        e.messagerie.maintenue = false
        if (!premierPlan) e.messagerie.arreter()
    }

    /**
     * Récupère les messages en attente sans WebSocket longue (réveil par
     * Firebase) : on se connecte le temps de recevoir le journal, puis on
     * se déconnecte. Rend les messages arrivés pendant cette synchronisation.
     */
    suspend fun synchroniser(rapide: Boolean = false): List<MessageRecu> = verrouSynchro.withLock {
        derniereSynchroComplete = false
        // Le processus vient peut-être d'être lancé par Firebase : le coffre est relu avant tout.
        session.relire()
        if (!connecte()) {
            Journal.event("internet_synchro", "sans_compte")
            return@withLock emptyList()
        }
        val e = ouvrirEspace(rapide)
        if (e == null) {
            Journal.event("internet_synchro", "espace_indisponible")
            return@withLock emptyList()
        }
        if (_chiffrement.value == EtatChiffrement.INDISPONIBLE) preparerEspace(e)
        // Sans clés, accuser réception du journal ferait perdre des messages illisibles ici.
        if (_chiffrement.value != EtatChiffrement.PRET) {
            Journal.event("internet_synchro", "cles_indisponibles")
            return@withLock emptyList()
        }
        val avant = e.base.nonLus(e.moi).map { it.texte("id") }.toSet()
        // Réactions vues en temps réel, déjà sous les yeux : seules celles de cette synchronisation comptent.
        e.messagerie.prendreReactions()
        val fini = try {
            e.messagerie.synchroniser()
        } finally {
            // Finday revenue au premier plan pendant la synchronisation : la connexion brève vient
            // d'être refermée sous ses yeux, le temps réel repart (demarrer est sans effet s'il tourne).
            if (premierPlan && _chiffrement.value == EtatChiffrement.PRET) e.messagerie.demarrer()
        }
        derniereSynchroComplete = fini
        Journal.event("internet_synchro", if (fini) "faite" else "echec_delai")
        // Clés prises sans vérification pour aller vite : la vérification se fait maintenant, la notification partie.
        if (verificationDue && !premierPlan) scope.launch { runCatching { preparerEspace(e) } }
        // Réactions à mes messages : une ligne « a réagi … à … » dans la notification de la discussion.
        val reactions = e.messagerie.prendreReactions()
            .filterNot { e.base.muette(it.conversation) }
            .distinctBy { it.message to it.par }
            .map { r ->
                val groupe = r.conversation.takeIf { it.startsWith("g:") }?.removePrefix("g:")
                val extrait = r.texteMessage.replace('\n', ' ').trim().let { if (it.length > 60) it.take(59).trimEnd() + "…" else it }
                val texte = if (extrait.isEmpty()) {
                    contexte.getString(R.string.internet_notif_reaction_sans_texte, ReactionsAffichees.caractere(r.code))
                } else {
                    contexte.getString(R.string.internet_notif_reaction, ReactionsAffichees.caractere(r.code), extrait)
                }
                MessageRecu(
                    "reaction:${r.message}:${r.par}", r.par, e.annuaire.nomPersonne(r.par) ?: "", texte, System.currentTimeMillis(),
                    groupeId = groupe, nomGroupe = groupe?.let { e.annuaire.nomGroupe(it) }.orEmpty(),
                )
            }
        reactions + e.base.nonLus(e.moi)
            .filter { it.texte("id") !in avant && !it.vrai("indechiffrable") && it.texte("type").let { t -> t.isEmpty() || t == "texte" } }
            // Discussion en sourdine : le message est rangé, mais aucune notification ne part.
            .filterNot { e.base.muette(it.texte("conversation")) }
            .map { m ->
                val auteur = m.texte("de")
                val groupe = m.texte("conversation").takeIf { it.startsWith("g:") }?.removePrefix("g:")
                MessageRecu(
                    m.texte("id"), auteur, e.annuaire.nomPersonne(auteur) ?: "", m.texte("texte"), m.entier("le") ?: 0L,
                    groupeId = groupe, nomGroupe = groupe?.let { e.annuaire.nomGroupe(it) }.orEmpty(),
                )
            }
    }

    /**
     * Ce que la notification peut dire dès le réveil, avant toute synchronisation : le nom de
     * l'expéditeur et du groupe tels que la base du téléphone les connaît, et la sourdine.
     * Aucune requête au serveur (clés locales, EspaceCompte.preparerLocal). Null sans compte.
     */
    suspend fun apercuReveil(conversation: String, de: String): ApercuReveil? {
        session.relire()
        if (!connecte()) return null
        val e = ouvrirEspace(rapide = true) ?: return null
        val groupe = conversation.takeIf { it.startsWith("g:") }?.removePrefix("g:")
        return ApercuReveil(
            nom = e.annuaire.nomPersonne(de).orEmpty(),
            groupeId = groupe,
            nomGroupe = groupe?.let { e.annuaire.nomGroupe(it) }.orEmpty(),
            muette = e.base.muette(conversation),
        )
    }

    // --- Notifications (Firebase) -------------------------------------------------------

    /**
     * Active Firebase (désactivé au démarrage, CDC 17), récupère le jeton de
     * l'appareil et le confie au serveur. Le message poussé ne contient
     * jamais de texte : il ne fait que réveiller Finday.
     */
    suspend fun activerNotifications(): Resultat {
        if (!connecte()) return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        return try {
            val messagerie = FirebaseMessaging.getInstance()
            messagerie.isAutoInitEnabled = true
            val jeton = messagerie.token.attendre()
            session.connecte { reseau.api.enregistrerJetonFcm(JetonFcm(jeton)) }.getOrThrow()
            prefs.edit().putBoolean(CLE_NOTIFICATIONS, true).apply()
            abonnerAnnonces()
            Journal.event("internet_notifications", "activees")
            Resultat.Reussi
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Journal.error("internet_notifications", e)
            Resultat.Echec(contexte.getString(R.string.internet_notifications_indisponibles), (e as? ErreurServeur)?.code)
        }
    }

    /**
     * Réveil d'essai : réinscrit le jeton, demande au serveur d'envoyer un réveil par Google à
     * chaque appareil du compte et compare le projet Firebase de la clé du serveur au nôtre.
     * C'est le seul moyen de voir un refus de Google : le réveil réel n'a personne à qui le dire.
     */
    suspend fun essayerNotifications(): DiagnosticNotifications {
        if (!connecte()) return DiagnosticNotifications.Echec(contexte.getString(R.string.internet_non_connecte))
        if (!androidx.core.app.NotificationManagerCompat.from(contexte).areNotificationsEnabled()) {
            return DiagnosticNotifications.CoupeesDansAndroid
        }
        val activation = activerNotifications()
        if (activation is Resultat.Echec) return DiagnosticNotifications.Echec(activation.message)
        return try {
            val essai = session.connecte { reseau.api.essayerReveil() }.getOrThrow()
            val notreProjet = com.google.firebase.FirebaseApp.getInstance().options.projectId.orEmpty()
            Journal.event("internet_essai", "${essai.appareils}_${essai.resultats.count { it.accepte }}")
            when {
                notreProjet.isNotEmpty() && essai.projet != notreProjet ->
                    DiagnosticNotifications.ProjetDifferent(essai.projet, notreProjet)
                essai.appareils == 0 -> DiagnosticNotifications.AucunAppareil
                essai.resultats.any { it.accepte } -> {
                    val energie = contexte.getSystemService(android.os.PowerManager::class.java)
                    val optimise = energie?.isIgnoringBatteryOptimizations(contexte.packageName) == false
                    DiagnosticNotifications.Envoye(optimise)
                }
                else -> DiagnosticNotifications.Refuse(essai.resultats.firstNotNullOfOrNull { it.erreur } ?: "INCONNU")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Journal.event("internet_essai", "echec_" + e.javaClass.simpleName)
            val message = if ((e as? ErreurServeur)?.code == "notifications_indisponibles") {
                contexte.getString(R.string.internet_essai_serveur_sans_cle)
            } else {
                contexte.getString(R.string.internet_erreur_reessayer)
            }
            DiagnosticNotifications.Echec(message)
        }
    }

    /** L'inverse : le serveur oublie le jeton, Firebase est coupé et le jeton détruit. */
    suspend fun desactiverNotifications() {
        prefs.edit().putBoolean(CLE_NOTIFICATIONS, false).apply()
        val messagerie = FirebaseMessaging.getInstance()
        runCatching { messagerie.unsubscribeFromTopic(SUJET_ANNONCES).attendre() }
        if (connecte()) {
            runCatching {
                val jeton = messagerie.token.attendre()
                session.connecte { reseau.api.retirerJetonFcm(JetonFcm(jeton)) }
            }
        }
        runCatching { messagerie.deleteToken().attendre() }
        messagerie.isAutoInitEnabled = false
        Journal.event("internet_notifications", "desactivees")
    }

    /**
     * Sujet Firebase des annonces à tous (FINDAY.md section 6) : un seul envoi du
     * serveur, quel que soit le nombre d'appareils. Idempotent ; sans effet
     * si les notifications Internet ne sont pas activées.
     */
    suspend fun abonnerAnnonces() {
        if (!notificationsActivees()) return
        runCatching { FirebaseMessaging.getInstance().subscribeToTopic(SUJET_ANNONCES).attendre() }
            .onFailure { Journal.event("internet_annonces", it.javaClass.simpleName) }
    }

    /**
     * Réglage « Recevoir les messages quand Finday est fermée ». Activé par défaut : avoir
     * connecté un compte Internet vaut acceptation de la messagerie Internet, et sans lui rien
     * n'arrive application fermée. Seul un choix explicite le coupe, et il reste coupé.
     */
    fun notificationsActivees(): Boolean = runCatching { prefs.getBoolean(CLE_NOTIFICATIONS, true) }.getOrDefault(false)

    /**
     * À chaque connexion du compte et à chaque démarrage : le serveur rattache
     * le jeton Firebase à la SESSION, et l'efface quand elle change (nouvelle
     * connexion, nouvelles clés). Le réglage, lui, reste vrai sur le téléphone :
     * sans réinscription, Finday fermée ne recevait plus ni message ni appel.
     * Idempotent côté serveur.
     */
    suspend fun reinscrireJeton(): Boolean {
        if (!connecte() || !notificationsActivees()) return false
        val inscrit = try {
            val messagerie = FirebaseMessaging.getInstance()
            messagerie.isAutoInitEnabled = true
            val jeton = messagerie.token.attendre()
            session.connecte { reseau.api.enregistrerJetonFcm(JetonFcm(jeton)) }.getOrThrow()
            Journal.event("internet_jeton", "inscrit")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Journal.event("internet_jeton", "echec_" + e.javaClass.simpleName)
            false
        }
        if (inscrit) derniereInscription = System.currentTimeMillis()
        abonnerAnnonces()
        return inscrit
    }

    @Volatile
    private var derniereInscription = 0L

    /**
     * Inscrit le jeton avec quelques reprises espacées : le réseau d'un téléphone qui vient de
     * démarrer ou de se réveiller n'est pas toujours prêt, et un seul essai laisserait Finday
     * sourde jusqu'au prochain lancement.
     */
    suspend fun garantirJeton() {
        for (attente in DELAIS_REPRISE_JETON) {
            if (reinscrireJeton() || !connecte() || !notificationsActivees()) return
            delay(attente)
        }
        reinscrireJeton()
    }

    /** Jeton renouvelé par Firebase : le serveur doit connaître le nouveau. */
    suspend fun envoyerJeton(jeton: String) {
        if (!connecte() || !notificationsActivees()) return
        session.connecte { reseau.api.enregistrerJetonFcm(JetonFcm(jeton)) }
        abonnerAnnonces()
    }

    // --- Interne ---------------------------------------------------------------------------

    private fun echec(e: Throwable) = Resultat.Echec(messageErreur(contexte, e), (e as? ErreurServeur)?.code)

    /** Au démarrage de l'application : le compte relu et l'espace ouvert, si une session existe. */
    private suspend fun restaurer() {
        session.relire()
        if (!connecte()) return
        ouvrirEspace()
        // Le nom ou le nom d'utilisateur ont pu changer ailleurs : relecture discrète, sans bloquer.
        session.connecte { reseau.api.moi() }.onSuccess { ranger(it) }
    }

    /** Retient le compte (pour l'afficher hors connexion) et fixe l'état. */
    private fun ranger(moi: Moi) {
        val numero = moi.telephone ?: ""
        // Un serveur plus ancien ne renvoie pas la liste : le numéro principal en tient lieu.
        val telephones = moi.telephones.ifEmpty { listOfNotNull(numero.takeIf { it.isNotEmpty() }) }
        _telephones.value = telephones
        val nomRequis = moi.pseudo.isNullOrEmpty()
        // Retenu à part : la déconnexion vide les préférences du compte, pas cette liste (discussions gardées).
        runCatching { archives.retenir(CompteConnu(moi.id, moi.nom, numero)) }
        prefs.edit()
            .putString(CLE_ID, moi.id)
            .putString(CLE_NUMERO, numero)
            .putString(CLE_TELEPHONES, telephones.joinToString(","))
            .putString(CLE_NOM, moi.nom)
            .putString(CLE_PSEUDO, moi.pseudo.orEmpty())
            .putBoolean(CLE_NOM_REQUIS, nomRequis)
            .apply {
                if (moi.email.isNotBlank()) putBoolean(CLE_TROUVABLE_EMAIL, moi.trouvableParEmail) else remove(CLE_TROUVABLE_EMAIL)
            }
            .apply()
        _trouvableParEmail.value = moi.trouvableParEmail.takeIf { moi.email.isNotBlank() }
        // Le numéro d'abord : un compte Google qui arrive sans numéro est invité à l'associer
        // avant de choisir son nom, sauf s'il a choisi de s'en passer (téléphone sans SIM).
        _etat.value = when {
            numero.isEmpty() && !sansNumero() -> EtatCompte.NumeroRequis(moi.id, moi.nom)
            nomRequis -> EtatCompte.NomRequis(moi.id, numero)
            else -> EtatCompte.Connecte(moi.id, numero, moi.nom)
        }
    }

    private fun trouvableEmailEnregistre(): Boolean? =
        if (prefs.contains(CLE_TROUVABLE_EMAIL)) prefs.getBoolean(CLE_TROUVABLE_EMAIL, true) else null

    private fun telephonesEnregistres(): List<String> {
        val liste = prefs.getString(CLE_TELEPHONES, null)?.split(",")?.filter { it.isNotEmpty() }.orEmpty()
        return liste.ifEmpty { listOfNotNull(prefs.getString(CLE_NUMERO, null)?.takeIf { it.isNotEmpty() }) }
    }

    private fun etatEnregistre(): EtatCompte {
        if (!connecte()) return EtatCompte.Deconnecte
        val id = prefs.getString(CLE_ID, null) ?: return EtatCompte.Deconnecte
        val numero = prefs.getString(CLE_NUMERO, "") ?: ""
        if (numero.isEmpty() && !sansNumero()) return EtatCompte.NumeroRequis(id, prefs.getString(CLE_NOM, "") ?: "")
        return if (prefs.getBoolean(CLE_NOM_REQUIS, false)) {
            EtatCompte.NomRequis(id, numero)
        } else {
            EtatCompte.Connecte(id, numero, prefs.getString(CLE_NOM, "") ?: "")
        }
    }

    /**
     * L'espace du compte (base, clés, temps réel). Créé à la demande, une
     * seule fois : le réveil Firebase peut arriver avant tout écran.
     */
    private suspend fun ouvrirEspace(rapide: Boolean = false): EspaceCompte? = verrouEspace.withLock {
        espace.value?.let { return@withLock it }
        val id = prefs.getString(CLE_ID, null)
            ?: session.connecte { reseau.api.moi() }.getOrNull()?.also { ranger(it) }?.id
            ?: return@withLock null
        val e = EspaceCompte(contexte, reseau, SERVEUR, session, id, scope)
        try {
            // Les contenus qui ne sont pas des appels valides sont écartés ici, avant le moteur d'appel.
            // La date du serveur lui parvient ramenée à l'horloge du téléphone : le moteur la compare à
            // celle-ci, et un téléphone en avance aurait sinon classé toute offre en appel manqué.
            e.messagerie.surAppel = { de, le, contenu ->
                com.finday.app.appels.MessageAppel.depuisJson(contenu)?.let { surMessageAppel?.invoke(de, reseau.horloge.versLocal(le), it) }
            }
            // Un blocage posé ailleurs (web, autre téléphone) s'applique tout de suite ici.
            e.messagerie.surBlocage = { personne, bloque -> blocages.appliquer(personne, bloque) }
            // Commandes du web : sur l'avis du serveur, et au rattrapage d'une connexion de Finday ouverte.
            // Une connexion brève de réveil Firebase n'en lit pas : son réveil de commande s'en charge.
            e.messagerie.surCommandesWeb = { avis -> if (avis || premierPlan) this@Internet.surCommandesWeb?.invoke() }
            // Réveil : clés locales tenues pour prêtes, vérification auprès du serveur après la synchronisation.
            if (rapide && e.preparerLocal()) {
                _chiffrement.value = e.chiffrement.value
                verificationDue = true
            } else {
                preparerEspace(e)
            }
        } catch (t: Throwable) {
            // Espace jamais publié : personne d'autre ne le tient, il s'arrête en entier, base comprise.
            // Sans cela sa file de trames et sa base restaient ouvertes jusqu'à l'arrêt du processus.
            // Lancé à part : l'appelant peut être annulé, et l'arrêt doit aller au bout quand même.
            scope.launch { e.fermer(fermerBase = true) }
            throw t
        }
        espace.value = e
        runCatching { migrerEtatLocal(e) }
        e
    }

    /** Espace ouvert par un réveil sans vérification des clés : elle reste à faire (EspaceCompte.preparerLocal). */
    @Volatile
    private var verificationDue = false

    /** Vrai si la dernière synchronisation est allée au bout (journal rattrapé), faux sur un délai dépassé ou sans clés. */
    @Volatile
    var derniereSynchroComplete = false
        private set

    /** Clés prêtes, puis temps réel si Finday est visible : jamais l'inverse (voir EspaceCompte.preparer). */
    private suspend fun preparerEspace(e: EspaceCompte) {
        verificationDue = false
        e.preparer()
        _chiffrement.value = e.chiffrement.value
        if (premierPlan && e.chiffrement.value == EtatChiffrement.PRET) e.messagerie.demarrer()
    }

    /** Session fermée (déconnexion, ou 401 du serveur) : tout ce qui touche au compte s'arrête. */
    private fun apresFermeture() {
        val ouvert = espace.value
        // L'espace nul est publié d'abord : les écrans (flatMapLatest) quittent la base du compte
        // avant qu'elle se ferme, au lieu de la rouvrir pour une dernière lecture.
        espace.value = null
        ouvert?.let { ancien ->
            // Réception coupée tout de suite, comme avant ; le reste de l'arrêt (travaux du compte
            // annulés et attendus, file fermée) suit à part : une fermeture décidée par le temps réel
            // lui-même (session refusée à la reconnexion) attendrait sinon sa propre fin.
            // La base se ferme aussi : sans cela chaque déconnexion laissait une connexion SQLite
            // ouverte jusqu'à l'arrêt du processus. Base.close attend la fin des opérations en
            // cours (écrans, actions lancées sur la portée de l'application) : rien ne plante.
            ancien.messagerie.arreter()
            scope.launch { ancien.fermer(fermerBase = true) }
        }
        _chiffrement.value = EtatChiffrement.PREPARATION
        demande = null
        _numeroSecondaire.value = null
        _telephones.value = emptyList()
        _trouvableParEmail.value = null
        // Le cache de découverte reste : il rattache les discussions gardées au numéro de leur correspondant, même sans compte.
        val decouverte = prefs.getString(CLE_DECOUVERTE, null)
        prefs.edit().clear().apply { if (decouverte != null) putString(CLE_DECOUVERTE, decouverte) }.apply()
        _etat.value = EtatCompte.Deconnecte
    }

    private companion object {
        const val CLE_ID = "compte_id"
        const val CLE_NUMERO = "compte_numero"
        const val CLE_TELEPHONES = "compte_telephones"

        /** Plus grande date qu'un JavaScript sait lire : la sourdine du web la prend pour « sans fin ». */
        const val SOURDINE_SANS_FIN = ReglagesInternet.SANS_FIN
        const val DELAI_RANGEMENT = 400L
        const val DELAI_CONNEXION_BREVE = 12_000L
        /** Délai laissé au serveur pour apprendre une déconnexion déjà faite sur l'appareil. */
        const val DELAI_FIN_SESSION_MS = 30_000L
        const val CLE_NOM = "compte_nom"
        const val CLE_PSEUDO = "compte_pseudo"
        const val CLE_EPINGLEES = "conversations_epinglees"
        const val CLE_ARCHIVEES = "conversations_archivees"
        const val CLE_NOM_REQUIS = "compte_nom_requis"
        const val CLE_TROUVABLE_EMAIL = "compte_trouvable_email"
        const val CLE_ASSOCIATIONS = "associations"

        /** Attente de la connexion temps réel avant d'envoyer un message d'appel. */
        const val DELAI_CONNEXION_APPEL = 10_000L
        const val CLE_SANS_NUMERO = "compte_sans_numero"
        const val CLE_DECOUVERTE = "decouverte"
        const val CLE_NOTIFICATIONS = "notifications"
        const val REPRISES_PROFIL = 2
        const val INTERVALLE_INSCRIPTION = 3_600_000L
        const val DELAI_REPRISE_PROFIL = 2_000L
        val DELAIS_REPRISE_JETON = longArrayOf(5_000L, 20_000L, 60_000L)
        const val SUJET_ANNONCES = "finday-annonces"
        const val MEMBRES_MAX = 40
        const val NOM_GROUPE_MAX = 100
    }
}

/** Un message de la base locale tel que l'écran le montre ; null pour un événement de groupe ou un réglage système. */
internal fun messageInternetDepuisJson(m: JsonObject, moi: String): MessageInternet? {
    // Les événements de groupe et les réglages système n'ont rien à montrer dans une discussion à deux.
    val type = m.texteOuNul("type")
    if (type != null && type != "texte") return null
    val sortant = m.texte("de") == moi
    val etat = when {
        m.vrai("supprime") -> EtatMessageInternet.SUPPRIME
        m.vrai("indechiffrable") -> EtatMessageInternet.ILLISIBLE
        !sortant -> EtatMessageInternet.RECU
        else -> when (m.texteOuNul("etat")) {
            "attente" -> EtatMessageInternet.ATTENTE
            "echec" -> EtatMessageInternet.ECHEC
            "remis" -> EtatMessageInternet.REMIS
            "lu" -> EtatMessageInternet.LU
            else -> EtatMessageInternet.ENVOYE
        }
    }
    return MessageInternet(
        m.texte("id"), m.texte("de"), m.texte("texte"), m.entier("le") ?: 0L, sortant, etat,
        remisLe = m.entier("remisLe") ?: 0L, luLe = m.entier("luLe") ?: 0L,
        reactions = if (etat == EtatMessageInternet.SUPPRIME) emptyList() else regrouperReactions(
            m.objet("reactions")?.mapValues { (_, v) -> (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content } ?: emptyMap(),
            moi,
        ),
        citation = m.objet("reponseA")?.takeIf { it.texte("id").isNotEmpty() && etat != EtatMessageInternet.SUPPRIME }
            ?.let { CitationInternet(it.texte("id"), it.texte("de"), it.texte("extrait")) },
        modifie = (m.entier("modifieLe") ?: 0L) > 0L && etat != EtatMessageInternet.SUPPRIME,
    )
}

/** Une saisie refusée avant tout appel au serveur : son message est déjà en langue de l'interface. */
private class ErreurSaisie(message: String) : Exception(message)

/** Une Task de Google Play Services attendue comme une fonction suspendue, sans bibliothèque de plus. */
private suspend fun <T> Task<T>.attendre(): T = suspendCancellableCoroutine { suite ->
    addOnSuccessListener { suite.resume(it) }
    addOnFailureListener { suite.resumeWithException(it) }
    addOnCanceledListener { suite.cancel() }
}
