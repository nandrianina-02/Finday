package com.finday.app.unichat.donnees

import kotlinx.serialization.Serializable

/* Les formes de l'API, reprises de packages/shared (types.ts, connexion.ts, cles.ts, decouverte.ts). */

@Serializable
data class SessionNatif(val jeton: String)

@Serializable
data class RefusServeur(
    val erreur: String,
    val message: String,
    /** Coffre de restauration (code_incorrect) ou code SMS (code_sms_incorrect) : essais encore permis. */
    val essaisRestants: Int? = null,
    /**
     * Code précis du refus, que l'appli traduit (le message n'existe qu'en français). Absent
     * d'un serveur plus ancien : le message est alors montré tel quel.
     */
    val code: String? = null,
    /** Valeurs citées par le message : délai d'attente, borne d'un texte ou d'une liste, nom d'une personne. */
    val secondes: Int? = null,
    val maximum: Int? = null,
    val minimum: Int? = null,
    val nom: String? = null,
)

@Serializable
data class Moi(
    val id: String,
    /** Vide pour un compte ouvert par son seul numéro. */
    val email: String = "",
    val nom: String = "",
    val pseudo: String? = null,
    /** Numéro vérifié par SMS (+261...), visible de soi seul : il sert à être trouvé. */
    val telephone: String? = null,
    /** Tous les numéros vérifiés du compte (deux au plus, le principal d'abord) : un téléphone à double SIM les rattache à un seul compte. */
    val telephones: List<String> = emptyList(),
    val trouvableParTelephone: Boolean = true,
    /** Les autres comptes me trouvent par mon adresse e-mail (réglage du compte, vrai par défaut côté serveur). */
    val trouvableParEmail: Boolean = true,
    /** Numéro qui attend le code reçu par SMS. */
    val verificationTelephone: VerificationTelephone? = null,
    /** « google », ou « telephone » pour un compte ouvert par son seul numéro. */
    val connexion: String = "google",
)

@Serializable
data class VerificationTelephone(val numero: String, val expireLe: Long)

@Serializable
data class DemandeConnexionTelephone(val demande: String, val numero: String, val expireLe: Long)

@Serializable
data class ConnexionTelephone(val demande: String, val code: String, val appareil: String)

@Serializable
data class DemandeTelephone(val numero: String)

/** Nom et nom d'utilisateur d'un compte ouvert par numéro, qui n'en a pas encore (PATCH api/moi). */
@Serializable
data class MajProfil(val nom: String, val pseudo: String)

/** PATCH api/moi : seul le réglage de recherche par e-mail change. */
@Serializable
data class MajTrouvableParEmail(val trouvableParEmail: Boolean)

/** Réponse de api/recherche : au plus une carte, vide quand rien ne correspond ou que la personne n'est pas trouvable. */
@Serializable
data class ReponseRecherche(val resultats: List<CarteProfil> = emptyList())

// --- Annuaire des clés (packages/shared/src/cles.ts) ----------------------------------

@Serializable
data class IdentiteCles(val signature: String, val echange: String, val preuve: String, val version: Int? = null)

/** L'identité telle que l'inscription l'envoie : le schéma du serveur est strict, sans « version ». */
@Serializable
data class IdentiteEnvoyee(val signature: String, val echange: String, val preuve: String)

@Serializable
data class AppareilCles(val numero: Int, val cleSigneeId: Long, val cleSigneeLe: Long, val clesUniques: Int)

@Serializable
data class EtatCles(val identite: IdentiteCles? = null, val appareilsInscrits: Int = 0, val appareil: AppareilCles? = null)

@Serializable
data class CleSigneeTransport(val id: Long, val cle: String, val signature: String)

@Serializable
data class CleUniqueTransport(val id: Long, val cle: String)

@Serializable
data class AppareilInscription(val cleSignee: CleSigneeTransport, val clesUniques: List<CleUniqueTransport>, val jeton: String)

@Serializable
data class InscriptionCles(val identite: IdentiteEnvoyee, val appareil: AppareilInscription)

@Serializable
data class RepriseCles(val numero: Int, val jeton: String)

@Serializable
data class EnvoiClesUniques(val cles: List<CleUniqueTransport>)

@Serializable
data class EnvoiCleSignee(val cleSignee: CleSigneeTransport)

// --- Personnes et groupes ----------------------------------------------------------------

@Serializable
data class CarteProfil(
    val id: String,
    val nom: String,
    val pseudo: String? = null,
    val photo: String? = null,
    val infos: String? = null,
    val estContact: Boolean = false,
    val estSoi: Boolean = false,
    /** Je l'ai bloquée. L'inverse n'est jamais révélé. */
    val bloque: Boolean = false,
)

@Serializable
data class GroupeCourt(val id: String, val nom: String)

@Serializable
data class ListeGroupes(val groupes: List<GroupeCourt>)

/** Création d'un groupe (schemaCreationGroupe, packages/shared) : le nom, et les membres autres que moi. */
@Serializable
data class CreationGroupe(val nom: String, val membres: List<String>)

/** Renommage d'un groupe (schemaMajGroupe, strict : seul le nom est envoyé). */
@Serializable
data class MajGroupe(val nom: String)

/** Membres à ajouter à un groupe (schemaAjoutMembres). */
@Serializable
data class AjoutMembres(val membres: List<String>)

/** Suppression de compte (schemaSuppressionCompte) : le nom d'utilisateur, recopié, en minuscules. */
@Serializable
data class SuppressionCompte(val confirmation: String)

/** Ajout d'une personne à mes contacts du serveur (schemaAjoutContact) : le serveur n'admet dans un groupe que mes contacts. */
@Serializable
data class AjoutContact(val id: String)

// --- Envoi chiffré (Chiffreur.chiffrer, apps/web/src/lib/chiffrement.ts) ---------------

@Serializable
data class DemandeAppareils(val comptes: List<String>)

/** Appareils inscrits d'un compte : pour qui chiffrer, sans consommer de clé unique. */
@Serializable
data class AppareilsDuCompte(val id: String, val identite: IdentiteCles, val appareils: List<Int>)

@Serializable
data class AppareilsDesComptes(val comptes: List<AppareilsDuCompte>)

@Serializable
data class DemandePaquet(val id: String, val appareils: List<Int>)

@Serializable
data class DemandePaquets(val comptes: List<DemandePaquet>)

@Serializable
data class PaquetAppareil(val numero: Int, val cleSignee: CleSigneeTransport, val cleUnique: CleUniqueTransport? = null)

@Serializable
data class PaquetsDuCompte(val id: String, val identite: IdentiteCles, val appareils: List<PaquetAppareil>)

@Serializable
data class ListePaquets(val comptes: List<PaquetsDuCompte>)

// --- Découverte des contacts et réveil (packages/shared/src/decouverte.ts) ---------------

@Serializable
data class DemandeDecouverte(val prefixes: List<String>)

@Serializable
data class Decouvert(val empreinte: String, val carte: CarteProfil)

@Serializable
data class ReponseDecouverte(val trouves: List<Decouvert>)

/** Jeton Firebase de l'appareil (POST et DELETE api/push/fcm). */
@Serializable
data class JetonFcm(val jeton: String)

/** Résultat du réveil d'essai pour un appareil (POST api/push/fcm/essai) : le code du refus de Google, jamais le jeton. */
@Serializable
data class ResultatAppareilEssai(val accepte: Boolean, val erreur: String? = null)

/** Réponse du réveil d'essai : projet Firebase de la clé du serveur, appareils joints et résultat de chacun. */
@Serializable
data class EssaiReveil(val projet: String, val appareils: Int, val resultats: List<ResultatAppareilEssai>)

// --- Connexion Google, numéro du profil, liaison d'appareil (packages/shared) -----------------

@Serializable
data class NonceNatif(val etat: String, val nonce: String)

@Serializable
data class ConnexionNatif(val etat: String, val jeton: String, val appareil: String)

@Serializable
data class CodeTelephone(val code: String)

@Serializable
data class AppareilRelie(val canal: String, val appareil: AppareilInscription)

@Serializable
data class ReponseLiaison(
    val cle: String,
    val preuve: String,
    /** Identité scellée : seul le donneur la joint à sa réponse (le receveur n'en a pas). */
    val cles: String? = null,
)

@Serializable
data class EtatLiaison(
    /** attente, repondu, cles, termine. */
    val etat: String,
    val role: String,
    val expireLe: Long = 0,
    val reponse: ReponseLiaison? = null,
    val cles: String? = null,
    val autre: String? = null,
)

@Serializable
data class EtatHistorique(val etat: String, val deposes: Int = 0, val morceaux: Int? = null, val cle: String? = null)

/** Fin du dépôt d'historique par le donneur : 0 morceau quand il n'y a rien à transmettre. */
@Serializable
data class FinHistorique(val morceaux: Int, val cle: String? = null)

// --- Finday dans UniChat (docs/FINDAY.md du dépôt UniChat, packages/shared/src/finday.ts) ---

@Serializable
data class ConfigFinday(
    val versionMin: Int = 0,
    val messagerieInternet: Boolean = true,
    val syncWeb: Boolean = true,
)

@Serializable
data class AppareilFinday(val versionCode: Int, val versionNom: String, val syncWeb: Boolean)

@Serializable
data class TexteAnnonce(val fr: String, val en: String? = null, val mg: String? = null)

@Serializable
data class AnnonceFinday(
    val id: String,
    val date: Long,
    val texte: TexteAnnonce,
    val lien: String? = null,
    val versionMin: Int? = null,
    val versionMax: Int? = null,
)

@Serializable
data class ReponseAnnonces(val annonces: List<AnnonceFinday> = emptyList())

@Serializable
data class MetaBloc(val type: String, val bloc: String, val majLe: Long = 0, val taille: Long = 0)

@Serializable
data class ListeBlocs(val blocs: List<MetaBloc> = emptyList())

@Serializable
data class DepotBloc(val donnees: String)

// --- Coffre de restauration de la sauvegarde en ligne (docs/FINDAY.md §14 d'UniChat) ---

@Serializable
data class EtatCoffre(val existe: Boolean = false, val detruit: Boolean = false, val essaisRestants: Int = 0)

/** La clé de la sauvegarde (base64 « URL », 43 caractères) et le code à 6 chiffres qui l'ouvrira. */
@Serializable
data class DepotCoffre(val cle: String, val code: String)

@Serializable
data class OuvertureCoffre(val code: String)

@Serializable
data class CleCoffre(val cle: String)

@Serializable
data class MajBloc(val majLe: Long = 0)

@Serializable
data class CommandeFinday(val id: String, val donnees: String, val creeLe: Long)

@Serializable
data class ListeCommandes(val commandes: List<CommandeFinday> = emptyList())

@Serializable
data class ResultatCommande(
    val etat: String,
    /** Raison d'un échec (FINDAY.md section 15) ; null omis à l'envoi, le serveur d'avant ne la connaît pas. */
    val motif: String? = null,
)

/** Session ouverte du compte (navigateur, téléphone) : AppareilConnecte de packages/shared. */
@Serializable
data class AppareilConnecte(
    val id: String,
    val plateforme: String = "",
    val appareil: String = "",
    val ville: String? = null,
    val pays: String? = null,
    val creeLe: Long = 0,
    val vuLe: Long = 0,
    val actuel: Boolean = false,
)

@Serializable
data class ListeAppareilsConnectes(val appareils: List<AppareilConnecte> = emptyList())

/** Navigateur qui attend d'être connecté par Finday : ce que l'utilisateur doit reconnaître avant d'accepter. */
@Serializable
data class InfosConnexionQr(
    val appareil: String = "",
    val ville: String? = null,
    val pays: String? = null,
    val expireLe: Long = 0,
)
