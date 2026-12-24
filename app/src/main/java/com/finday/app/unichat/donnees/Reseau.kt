package com.finday.app.unichat.donnees

import android.content.Context
import com.finday.app.R
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Le serveur ajoute des champs au fil des versions : l'appli ignore ceux qu'elle ne connaît pas. */
val JsonUniChat = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/**
 * Pose le jeton de session sur chaque requête, et range celui que le serveur
 * renvoie quand il le renouvelle (en-tête X-UniChat-Jeton) : l'ancien ne vaut
 * plus après un court délai de grâce, et le réutiliser fermerait la session.
 */
class IntercepteurJeton(private val stockage: StockageJeton) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        // Fin de session : la requête porte le jeton de la session déjà oubliée par l'appareil.
        // Elle passe telle quelle, et un jeton renouvelé dans la réponse ne doit pas la rouvrir.
        if (chain.request().header("Authorization") != null) return chain.proceed(chain.request())
        val requete = when (val lecture = stockage.lecture()) {
            is LectureJeton.Present -> chain.request().newBuilder().header("Authorization", "Bearer ${lecture.jeton}").build()
            // Envoyer la requête sans jeton donnerait un 401 trompeur : mieux vaut un échec réseau, sans conséquence sur la session.
            LectureJeton.Illisible, LectureJeton.Perdu -> throw IOException("Jeton de session momentanément illisible")
            LectureJeton.Absent -> chain.request()
        }
        val reponse = chain.proceed(requete)
        reponse.header("X-UniChat-Jeton")?.let(stockage::ecrire)
        return reponse
    }
}

/** Seules les routes dont la messagerie de Finday a besoin : groupes (lecture et création), pas de gestion avancée. */
interface UniChatApi {
    /** Connexion Google native, première étape : le nonce que Google placera dans son jeton. */
    @POST("api/auth/natif/nonce")
    suspend fun nonce(): NonceNatif

    /** Seconde étape : le jeton d'identité Google contre une session. */
    @POST("api/auth/natif")
    suspend fun connexion(@Body demande: ConnexionNatif): SessionNatif

    /** Inscription ou connexion par numéro : un code part par SMS, puis il ouvre la session. */
    @POST("api/auth/telephone")
    suspend fun demanderConnexionTelephone(@Body demande: DemandeTelephone): DemandeConnexionTelephone

    @POST("api/auth/telephone/verifier")
    suspend fun connexionTelephone(@Body connexion: ConnexionTelephone): SessionNatif

    /** Le jeton est fourni à part : l'appareil a déjà oublié la session quand le serveur en est prévenu. */
    @POST("api/auth/deconnexion")
    suspend fun deconnexion(@Header("Authorization") autorisation: String)

    @GET("api/moi")
    suspend fun moi(): Moi

    /** Numéro à associer au compte connecté : un code part par SMS, puis il est saisi. */
    @POST("api/moi/telephone")
    suspend fun demanderTelephone(@Body demande: DemandeTelephone): Moi

    @POST("api/moi/telephone/verifier")
    suspend fun verifierTelephone(@Body code: CodeTelephone): Moi

    /** Second numéro du compte (SIM 2) : un code part par SMS vers lui. Réponse comme api/moi. */
    @POST("api/moi/telephones")
    suspend fun demanderTelephoneSecondaire(@Body demande: DemandeTelephone): Moi

    @POST("api/moi/telephones/verifier")
    suspend fun verifierTelephoneSecondaire(@Body code: CodeTelephone): Moi

    /** Retire le numéro secondaire ; le « + » est encodé à la main (%2B) pour rester sans ambiguïté dans le chemin. */
    @DELETE("api/moi/telephones/{numero}")
    suspend fun retirerTelephone(@Path("numero", encoded = true) numero: String): Moi

    /** Nom et nom d'utilisateur choisis à l'accueil d'un compte ouvert par numéro. */
    @PATCH("api/moi")
    suspend fun majProfil(@Body maj: MajProfil): Moi

    /** « Trouvable par mon adresse e-mail » (schemaMajProfil est strict : ce seul champ est envoyé). */
    @PATCH("api/moi")
    suspend fun majTrouvableParEmail(@Body maj: MajTrouvableParEmail): Moi

    /**
     * Recherche exacte par adresse e-mail, nom d'utilisateur ou numéro (30 par 10 minutes).
     * Une adresse non trouvable donne une liste vide, sans dire si le compte existe.
     */
    @GET("api/recherche")
    suspend fun recherche(@Query("q") q: String): ReponseRecherche

    // --- Annuaire des clés --------------------------------------------------------------

    @GET("api/cles")
    suspend fun etatCles(): EtatCles

    @POST("api/cles/identite")
    suspend fun inscrireCles(@Body inscription: InscriptionCles): EtatCles

    /** Identité neuve : les autres appareils inscrits sont effacés ; exige une connexion de moins de 24 h. */
    @POST("api/cles/reinitialisation")
    suspend fun reinitialiserCles(@Body inscription: InscriptionCles): EtatCles

    @POST("api/cles/reprendre")
    suspend fun reprendreCles(@Body reprise: RepriseCles): EtatCles

    /** Appareil relié : il s'inscrit au nom de la liaison. */
    @POST("api/cles/appareil")
    suspend fun relierAppareil(@Body relie: AppareilRelie): EtatCles

    @POST("api/cles/uniques")
    suspend fun ajouterClesUniques(@Body envoi: EnvoiClesUniques): EtatCles

    @PUT("api/cles/signee")
    suspend fun publierCleSignee(@Body envoi: EnvoiCleSignee): EtatCles

    @POST("api/cles/appareils")
    suspend fun appareilsCles(@Body demande: DemandeAppareils): AppareilsDesComptes

    @POST("api/cles/paquets")
    suspend fun paquets(@Body demande: DemandePaquets): ListePaquets

    // --- Liaison et historique ---------------------------------------------------------

    @GET("api/cles/liaisons/{canal}")
    suspend fun liaison(@Path("canal") canal: String): EtatLiaison

    @POST("api/cles/liaisons/{canal}/reponse")
    suspend fun repondreLiaison(@Path("canal") canal: String, @Body reponse: ReponseLiaison): EtatLiaison

    @GET("api/cles/liaisons/{canal}/historique")
    suspend fun etatHistorique(@Path("canal") canal: String): EtatHistorique

    @GET("api/cles/liaisons/{canal}/historique/{indice}")
    suspend fun morceauHistorique(@Path("canal") canal: String, @Path("indice") indice: Int): ResponseBody

    @DELETE("api/cles/liaisons/{canal}/historique")
    suspend fun supprimerHistorique(@Path("canal") canal: String)

    /** Donneur : fin du dépôt d'historique (0 morceau : rien à transmettre). */
    @POST("api/cles/liaisons/{canal}/historique")
    suspend fun finirHistorique(@Path("canal") canal: String, @Body fin: FinHistorique)

    // --- Connexion d'un navigateur par QR code (FINDAY.md section 9) ---------------------

    /** 404 : ce n'est pas une connexion en attente (navigateur déjà connecté au compte). */
    @GET("api/auth/qr/{canal}/infos")
    suspend fun infosConnexionQr(@Path("canal") canal: String): InfosConnexionQr

    /** Ouvre la session du navigateur sur ce compte ; la liaison standard suit. */
    @POST("api/auth/qr/{canal}/approuver")
    suspend fun approuverConnexionQr(@Path("canal") canal: String)

    // --- Appareils connectés au compte ---------------------------------------------------

    @GET("api/sessions")
    suspend fun appareilsConnectes(): ListeAppareilsConnectes

    @DELETE("api/sessions/{id}")
    suspend fun deconnecterAppareil(@Path("id") id: String)

    // --- Finday dans UniChat (docs/FINDAY.md, section 6) -------------------------------

    @GET("api/finday/config")
    suspend fun findayConfig(): ConfigFinday

    /** Réponse 204 : le serveur n'écrit que si une valeur change ou si le dernier rapport a plus de 12 h. */
    @POST("api/finday/appareil")
    suspend fun findayAppareil(@Body appareil: AppareilFinday)

    @GET("api/finday/annonces")
    suspend fun findayAnnonces(): ReponseAnnonces

    /** Liste des blocs d'un type, sans leur contenu. */
    @GET("api/finday/sync")
    suspend fun findayBlocs(@Query("type") type: String, @Query("depuis") depuis: Long = 0): ListeBlocs

    @PUT("api/finday/sync/{type}/{bloc}")
    suspend fun findayDeposer(@Path("type") type: String, @Path("bloc") bloc: String, @Body depot: DepotBloc): MajBloc

    @DELETE("api/finday/sync/{type}/{bloc}")
    suspend fun findayRetirerBloc(@Path("type") type: String, @Path("bloc") bloc: String)

    /** Efface toutes les copies du compte. */
    @DELETE("api/finday/sync")
    suspend fun findayEffacer()

    /** Même effacement, pour la session qui vient de se fermer (déconnexion). */
    @DELETE("api/finday/sync")
    suspend fun findayEffacerAvec(@Header("Authorization") autorisation: String)

    @GET("api/finday/commandes")
    suspend fun findayCommandes(): ListeCommandes

    @POST("api/finday/commandes/{id}")
    suspend fun findayResultat(@Path("id") id: String, @Body resultat: ResultatCommande)

    // --- Coffre de restauration (docs/FINDAY.md §14) ------------------------------------

    @GET("api/finday/coffre")
    suspend fun findayCoffre(): EtatCoffre

    /** Crée ou remplace (changement de code : même clé, nouveau code) ; les essais repartent à 10. */
    @PUT("api/finday/coffre")
    suspend fun findayDeposerCoffre(@Body depot: DepotCoffre): EtatCoffre

    /** 403 code_incorrect (essaisRestants), 410 coffre_detruit, 404 sans coffre. */
    @POST("api/finday/coffre/ouvrir")
    suspend fun findayOuvrirCoffre(@Body ouverture: OuvertureCoffre): CleCoffre

    @DELETE("api/finday/coffre")
    suspend fun findaySupprimerCoffre()

    // --- Personnes et groupes -----------------------------------------------------------

    @GET("api/personnes/{id}")
    suspend fun personne(@Path("id") id: String): CarteProfil

    @GET("api/groupes")
    suspend fun groupes(): ListeGroupes

    /** Le groupe dans la forme du web (Groupe, packages/shared) : il se range tel quel dans la base. */
    @GET("api/groupes/{id}")
    suspend fun groupe(@Path("id") id: String): JsonObject

    /** Crée le groupe (réponse 201 : le groupe dans la forme du web). Les membres doivent être de mes contacts. */
    @POST("api/groupes")
    suspend fun creerGroupe(@Body creation: CreationGroupe): JsonObject

    /** Renomme le groupe (administrateur seulement) ; la réponse est le groupe à jour. */
    @PATCH("api/groupes/{id}")
    suspend fun majGroupe(@Path("id") id: String, @Body maj: MajGroupe): JsonObject

    /** Ajoute des membres (administrateur seulement, parmi mes contacts) ; la réponse est le groupe à jour. */
    @POST("api/groupes/{id}/membres")
    suspend fun ajouterMembres(@Path("id") id: String, @Body ajout: AjoutMembres): JsonObject

    /** Retire un membre (administrateur) ou me retire moi-même (départ, sans condition) ; réponse 204. */
    @DELETE("api/groupes/{id}/membres/{membre}")
    suspend fun retirerMembre(@Path("id") id: String, @Path("membre") membre: String)

    @POST("api/groupes/{id}/admins/{membre}")
    suspend fun nommerAdmin(@Path("id") id: String, @Path("membre") membre: String): JsonObject

    /** Supprime le compte et tout ce qu'il possède sur le serveur ; le nom d'utilisateur recopié fait office de confirmation (204). */
    @HTTP(method = "DELETE", path = "api/moi", hasBody = true)
    suspend fun supprimerCompte(@Body suppression: SuppressionCompte)

    /** Idempotent côté serveur ; la réponse est la carte de la personne. */
    @POST("api/contacts")
    suspend fun ajouterContact(@Body ajout: AjoutContact): JsonObject

    // --- Blocage et signalement (docs/FINDAY.md §13) -----------------------------------

    @GET("api/blocages")
    suspend fun bloques(): ListeBloques

    /** Idempotent (201) ; la réponse est la carte avec bloque = true. */
    @POST("api/blocages")
    suspend fun bloquer(@Body demande: DemandeBlocage): CarteProfil

    @DELETE("api/blocages/{id}")
    suspend fun debloquer(@Path("id") id: String): CarteProfil

    /** 201 { ok: true }, 429 au-delà de 20 par jour. */
    @POST("api/signalements")
    suspend fun signaler(@Body signalement: DemandeSignalement)

    // --- Découverte des contacts et réveil ---------------------------------------------

    @POST("api/decouverte")
    suspend fun decouvrir(@Body demande: DemandeDecouverte): ReponseDecouverte

    /** Serveurs STUN et TURN (identifiants temporaires) pour les appels voix par Internet. */
    @GET("api/appels/ice")
    suspend fun serveursIce(): com.finday.app.appels.ReponseIce

    @POST("api/push/fcm")
    suspend fun enregistrerJetonFcm(@Body jeton: JetonFcm)

    /** Le serveur répond 204 : un corps DELETE passe par la méthode HTTP dédiée ci-dessous. */
    @POST("api/push/fcm/essai")
    suspend fun essayerReveil(): EssaiReveil

    @HTTP(method = "DELETE", path = "api/push/fcm", hasBody = true)
    suspend fun retirerJetonFcm(@Body jeton: JetonFcm)

    @HTTP(method = "DELETE", path = "api/push/fcm", hasBody = true)
    suspend fun retirerJetonFcmAvec(@Header("Authorization") autorisation: String, @Body jeton: JetonFcm)
}

/**
 * Écart entre l'horloge du serveur et celle du téléphone, estimé sur l'en-tête HTTP `Date` des
 * réponses du serveur (la poignée de main du temps réel passe par le même client). Les dates
 * posées par le serveur (`le` d'une entrée) se comparent ainsi à l'heure du téléphone même
 * fausse : une horloge en avance de plus de 45 s classait sinon chaque offre d'appel en manquée,
 * et l'appelant voyait « injoignable » (FINDAY.md, section 12). Rien n'est envoyé ni ajouté au
 * protocole : seul l'en-tête déjà reçu est lu.
 */
class HorlogeServeur : Interceptor {
    /** Heure du serveur moins heure du téléphone, en millisecondes ; null tant qu'aucune réponse datée n'est venue. */
    @Volatile
    var ecart: Long? = null
        private set

    override fun intercept(chain: Interceptor.Chain): Response {
        val reponse = chain.proceed(chain.request())
        noter(reponse)
        return reponse
    }

    private fun noter(reponse: Response) {
        val date = reponse.headers.getDate("Date") ?: return
        val envoi = reponse.sentRequestAtMillis
        val reception = reponse.receivedResponseAtMillis
        // Un aller-retour très long rend l'estimation trop imprécise : la précédente est gardée.
        if (envoi <= 0L || reception < envoi || reception - envoi > ALLER_RETOUR_MAX) return
        // L'en-tête est tronqué à la seconde : le milieu de cette seconde, face au milieu de l'aller-retour.
        ecart = date.time + 500L - (envoi + reception) / 2
    }

    /**
     * Date du serveur [le] ramenée à l'horloge du téléphone. Absente ou nulle, elle vaut
     * [maintenant] : un message sans date n'est jamais tenu pour périmé. Jamais dans le futur
     * non plus, sinon une offre sonnerait plus longtemps que le délai d'absence.
     */
    fun versLocal(le: Long, maintenant: Long = System.currentTimeMillis()): Long {
        if (le <= 0L) return maintenant
        return minOf(le - (ecart ?: 0L), maintenant)
    }

    private companion object {
        const val ALLER_RETOUR_MAX = 10_000L
    }
}

class Reseau(serveur: String, stockage: StockageJeton) {
    /** Déclarée avant le client, qui la reçoit comme intercepteur. */
    val horloge = HorlogeServeur()

    val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(IntercepteurJeton(stockage))
        .addInterceptor(horloge)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val api: UniChatApi = Retrofit.Builder()
        .baseUrl(serveur)
        .client(client)
        .addConverterFactory(JsonUniChat.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(UniChatApi::class.java)
}

/**
 * Une erreur du serveur, avec son code stable et son message en français. [code] est le code
 * général (champ `erreur`, sur lequel l'appli décide) ; [detail] garde le refus entier, dont
 * le code précis qui sert à traduire le message.
 */
class ErreurServeur(
    val statut: Int,
    val code: String,
    message: String,
    val essaisRestants: Int? = null,
    val detail: RefusServeur? = null,
) : Exception(message)

/** Code d'un refus sans corps lisible (page d'erreur d'un intermédiaire, serveur qui redémarre). */
private const val CODE_SANS_CORPS = "inconnu"

/** Le message à montrer pour une erreur, réseau ou serveur (chaînes de strings_internet.xml). */
fun messageErreur(contexte: Context, e: Throwable): String = when (e) {
    // Sans réponse du serveur à relayer, le message vient des chaînes : le texte de secours
    // d'[appel] n'existe qu'en français et ne dit rien d'utile (« Le serveur a répondu 502. »).
    is ErreurServeur -> if (e.code == CODE_SANS_CORPS) {
        contexte.getString(R.string.internet_erreur_reessayer)
    } else {
        messageServeur(contexte, e)
    }
    // Ces deux erreurs portent déjà un message en langue de l'interface.
    is ErreurLiaison, is ErreurGoogle -> e.message ?: contexte.getString(R.string.internet_erreur_generique)
    is IOException -> contexte.getString(R.string.internet_erreur_reseau)
    else -> contexte.getString(R.string.internet_erreur_reessayer)
}

/** Un appel à l'API, ses refus ramenés à ErreurServeur ({ erreur, message } du serveur). */
suspend fun <T> appel(bloc: suspend () -> T): Result<T> = try {
    Result.success(bloc())
} catch (e: HttpException) {
    val corps = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
    val refus = corps?.let { runCatching { JsonUniChat.decodeFromString(RefusServeur.serializer(), it) }.getOrNull() }
    Result.failure(ErreurServeur(e.code(), refus?.erreur ?: CODE_SANS_CORPS, refus?.message ?: "Le serveur a répondu ${e.code()}.", refus?.essaisRestants, refus))
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

/**
 * Le message d'un refus du serveur dans la langue de l'interface. Le serveur ne rédige qu'en
 * français : son code précis (champ `code`) désigne la chaîne traduite. Code absent (serveur
 * plus ancien) ou inconnu de cette version : le message du serveur, tel quel.
 */
fun messageServeur(contexte: Context, e: ErreurServeur): String =
    traductionRefus(contexte, e.detail) ?: e.message ?: contexte.getString(R.string.internet_erreur_generique)

private fun traductionRefus(contexte: Context, refus: RefusServeur?): String? {
    if (refus == null) return null
    val code = refus.code ?: return null
    val r = contexte.resources
    return when (code) {
        // Refus qui citent une valeur : sans elle, le message du serveur reste plus juste.
        "trop_de_demandes" -> refus.secondes?.let { r.getQuantityString(R.plurals.internet_err_trop_de_demandes, it, it) }
        "code_sms_incorrect" -> refus.essaisRestants?.let {
            if (it > 0) r.getQuantityString(R.plurals.internet_err_code_sms_incorrect, it, it) else contexte.getString(R.string.internet_err_code_sms_epuise)
        }
        "texte_trop_long" -> refus.maximum?.let { contexte.getString(R.string.internet_err_texte_trop_long, it) }
        "texte_trop_court" -> refus.minimum?.let { contexte.getString(R.string.internet_err_texte_trop_court, it) }
        "contacts_max" -> refus.maximum?.let { contexte.getString(R.string.internet_err_contacts_max, it) }
        "membres_max" -> refus.maximum?.let { contexte.getString(R.string.internet_err_membres_max, it) }
        "membre_bloque" -> refus.nom?.let { contexte.getString(R.string.internet_err_membre_bloque, it) }
        "membre_reserve" -> refus.nom?.let { contexte.getString(R.string.internet_err_membre_reserve, it) }
        else -> REFUS_TRADUITS[code]?.let { contexte.getString(it) }
    }
}

/**
 * Codes précis du serveur (apps/server, lib/erreurs.ts et routes) et leur chaîne. Les codes
 * généraux (requete_invalide, interdit, introuvable, conflit) n'y sont pas : leur message
 * varie d'un refus à l'autre, il est montré tel quel.
 */
private val REFUS_TRADUITS: Map<String, Int> = mapOf(
    "non_connecte" to R.string.internet_non_connecte,
    "interne" to R.string.internet_err_interne,
    "session_compromise" to R.string.internet_err_session_compromise,
    "trop_de_codes" to R.string.internet_err_trop_de_codes,
    "configuration" to R.string.internet_err_configuration,
    "etat_invalide" to R.string.internet_err_etat_invalide,
    "email_non_verifie" to R.string.internet_err_email_non_verifie,
    "google" to R.string.internet_err_google,
    "compte_suspendu" to R.string.internet_err_compte_suspendu,
    "reconnexion_requise" to R.string.internet_err_reconnexion_requise,
    "sms_non_configure" to R.string.internet_err_sms_non_configure,
    "sms_indisponible" to R.string.internet_err_sms_indisponible,
    "numero_invalide" to R.string.internet_numero_invalide,
    "numero_sans_sms" to R.string.internet_err_numero_sans_sms,
    "code_sms_format" to R.string.internet_err_code_sms_format,
    "numero_deja_le_votre" to R.string.internet_err_numero_deja_le_votre,
    "numero_deja_au_compte" to R.string.internet_err_numero_deja_au_compte,
    "numero_autre_compte" to R.string.internet_err_numero_autre_compte,
    "numero_principal_requis" to R.string.internet_err_numero_principal_requis,
    "numeros_max" to R.string.internet_err_numeros_max,
    "numero_secondaire_impossible" to R.string.internet_err_numero_secondaire_impossible,
    "numero_principal_ici" to R.string.internet_err_numero_principal_ici,
    "numero_connexion_autre_compte" to R.string.internet_err_numero_connexion_autre_compte,
    "numero_connexion_non_retirable" to R.string.internet_err_numero_connexion_non_retirable,
    "verification_expiree" to R.string.internet_err_verification_expiree,
    "demande_expiree" to R.string.internet_err_demande_expiree,
    "code_sms_expire" to R.string.internet_code_expire,
    "code_sms_bloque" to R.string.internet_err_code_sms_bloque,
    "code_sms_deja_utilise" to R.string.internet_err_code_sms_deja_utilise,
    "nom_requis" to R.string.internet_nom_invalide,
    "nom_reserve" to R.string.internet_err_nom_reserve,
    "pseudo_caracteres" to R.string.internet_err_pseudo_caracteres,
    "pseudo_deux_points" to R.string.internet_err_pseudo_deux_points,
    "pseudo_point_final" to R.string.internet_err_pseudo_point_final,
    "pseudo_reserve" to R.string.internet_err_pseudo_reserve,
    "pseudo_pris" to R.string.internet_err_pseudo_pris,
    "confirmation_incorrecte" to R.string.internet_err_confirmation_incorrecte,
    "personne_introuvable" to R.string.internet_err_personne_introuvable,
    "ajout_soi_meme" to R.string.internet_err_ajout_soi_meme,
    "appareil_deconnecte" to R.string.internet_err_appareil_deconnecte,
    "cles_deja_presentes" to R.string.internet_err_cles_deja_presentes,
    "identite_existante" to R.string.internet_err_identite_existante,
    "appareil_inconnu" to R.string.internet_err_appareil_inconnu,
    "appareil_sans_cles" to R.string.internet_err_appareil_sans_cles,
    "compte_sans_cles" to R.string.internet_err_compte_sans_cles,
    "appareil_non_relie" to R.string.internet_liaison_donner_pas_pret,
    "liaison_inconnue" to R.string.internet_err_liaison_inconnue,
    "liaison_expiree" to R.string.internet_liaison_expire,
    "liaison_meme_appareil" to R.string.internet_err_liaison_meme_appareil,
    "liaison_deja_lue" to R.string.internet_err_liaison_deja_lue,
    "liaison_cles_manquantes" to R.string.internet_err_liaison_cles_manquantes,
    "liaison_sans_cles" to R.string.internet_err_liaison_sans_cles,
    "liaison_donneur_seul" to R.string.internet_err_liaison_donneur_seul,
    "liaison_non_lue" to R.string.internet_err_liaison_non_lue,
    "liaison_autre_appareil" to R.string.internet_err_liaison_autre_appareil,
    "liaison_cles_attendues" to R.string.internet_err_liaison_cles_attendues,
    "liaison_utilisee" to R.string.internet_err_liaison_utilisee,
    "liaison_inachevee" to R.string.internet_err_liaison_inachevee,
    "historique_deja_depose" to R.string.internet_err_historique_deja_depose,
    "historique_incomplet" to R.string.internet_err_historique_incomplet,
    "connexion_qr_inconnue" to R.string.internet_err_connexion_qr_inconnue,
    "connexion_qr_expiree" to R.string.internet_err_connexion_qr_expiree,
    "connexion_qr_deja_approuvee" to R.string.internet_err_connexion_qr_deja_approuvee,
    "finday_sync_coupee" to R.string.internet_err_finday_sync_coupee,
    "quota_finday" to R.string.internet_err_quota_finday,
    "coffre_indisponible" to R.string.restau_coffre_indisponible,
    "coffre_illisible" to R.string.internet_err_coffre_illisible,
    "coffre_detruit" to R.string.internet_err_coffre_detruit,
    "coffre_absent" to R.string.internet_err_coffre_absent,
    "cle_coffre_invalide" to R.string.internet_err_cle_coffre_invalide,
    "notifications_indisponibles" to R.string.internet_notifications_indisponibles,
    "groupe_introuvable" to R.string.internet_err_groupe_introuvable,
    "admin_requis" to R.string.internet_groupe_admin_requis,
    "nom_groupe_requis" to R.string.internet_err_nom_groupe_requis,
    "membres_requis" to R.string.internet_err_membres_requis,
    "membres_hors_contacts" to R.string.internet_err_membres_hors_contacts,
    "membres_deja_presents" to R.string.internet_err_membres_deja_presents,
    "membre_absent" to R.string.internet_err_membre_absent,
    "blocage_soi_meme" to R.string.internet_err_blocage_soi_meme,
    "signalement_soi_meme" to R.string.internet_err_signalement_soi_meme,
    "signalement_messages_autrui" to R.string.internet_err_signalement_messages_autrui,
    "signalement_propres_messages" to R.string.internet_err_signalement_propres_messages,
)
