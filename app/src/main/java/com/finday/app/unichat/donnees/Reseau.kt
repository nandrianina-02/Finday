package com.finday.app.unichat.donnees

import android.content.Context
import com.finday.app.R
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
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
        val jeton = stockage.lire()
        val requete = if (jeton != null) {
            chain.request().newBuilder().header("Authorization", "Bearer $jeton").build()
        } else {
            chain.request()
        }
        val reponse = chain.proceed(requete)
        reponse.header("X-UniChat-Jeton")?.let(stockage::ecrire)
        return reponse
    }
}

/** Seules les routes dont la messagerie de Finday a besoin : pas de groupes à créer, de liaison ni d'historique. */
interface UniChatApi {
    /** Inscription ou connexion par numéro : un code part par SMS, puis il ouvre la session. */
    @POST("api/auth/telephone")
    suspend fun demanderConnexionTelephone(@Body demande: DemandeTelephone): DemandeConnexionTelephone

    @POST("api/auth/telephone/verifier")
    suspend fun connexionTelephone(@Body connexion: ConnexionTelephone): SessionNatif

    @POST("api/auth/deconnexion")
    suspend fun deconnexion()

    @GET("api/moi")
    suspend fun moi(): Moi

    /** Nom et nom d'utilisateur choisis à l'accueil d'un compte ouvert par numéro. */
    @PATCH("api/moi")
    suspend fun majProfil(@Body maj: MajProfil): Moi

    // --- Annuaire des clés --------------------------------------------------------------

    @GET("api/cles")
    suspend fun etatCles(): EtatCles

    @POST("api/cles/identite")
    suspend fun inscrireCles(@Body inscription: InscriptionCles): EtatCles

    @POST("api/cles/reprendre")
    suspend fun reprendreCles(@Body reprise: RepriseCles): EtatCles

    @POST("api/cles/uniques")
    suspend fun ajouterClesUniques(@Body envoi: EnvoiClesUniques): EtatCles

    @PUT("api/cles/signee")
    suspend fun publierCleSignee(@Body envoi: EnvoiCleSignee): EtatCles

    @POST("api/cles/appareils")
    suspend fun appareilsCles(@Body demande: DemandeAppareils): AppareilsDesComptes

    @POST("api/cles/paquets")
    suspend fun paquets(@Body demande: DemandePaquets): ListePaquets

    // --- Personnes et groupes -----------------------------------------------------------

    @GET("api/personnes/{id}")
    suspend fun personne(@Path("id") id: String): CarteProfil

    @GET("api/groupes")
    suspend fun groupes(): ListeGroupes

    /** Le groupe dans la forme du web (Groupe, packages/shared) : il se range tel quel dans la base. */
    @GET("api/groupes/{id}")
    suspend fun groupe(@Path("id") id: String): JsonObject

    // --- Découverte des contacts et réveil ---------------------------------------------

    @POST("api/decouverte")
    suspend fun decouvrir(@Body demande: DemandeDecouverte): ReponseDecouverte

    @POST("api/push/fcm")
    suspend fun enregistrerJetonFcm(@Body jeton: JetonFcm)

    /** Le serveur répond 204 : un corps DELETE passe par la méthode HTTP dédiée ci-dessous. */
    @HTTP(method = "DELETE", path = "api/push/fcm", hasBody = true)
    suspend fun retirerJetonFcm(@Body jeton: JetonFcm)
}

class Reseau(serveur: String, stockage: StockageJeton) {
    val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(IntercepteurJeton(stockage))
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

/** Une erreur du serveur, avec son code stable et son message en français. */
class ErreurServeur(val statut: Int, val code: String, message: String) : Exception(message)

/** Le message à montrer pour une erreur, réseau ou serveur (chaînes de strings_internet.xml). */
fun messageErreur(contexte: Context, e: Throwable): String = when (e) {
    is ErreurServeur -> e.message ?: contexte.getString(R.string.internet_erreur_generique)
    is IOException -> contexte.getString(R.string.internet_erreur_reseau)
    else -> contexte.getString(R.string.internet_erreur_reessayer)
}

/** Un appel à l'API, ses refus ramenés à ErreurServeur ({ erreur, message } du serveur). */
suspend fun <T> appel(bloc: suspend () -> T): Result<T> = try {
    Result.success(bloc())
} catch (e: HttpException) {
    val corps = runCatching { e.response()?.errorBody()?.string() }.getOrNull()
    val refus = corps?.let { runCatching { JsonUniChat.decodeFromString(RefusServeur.serializer(), it) }.getOrNull() }
    Result.failure(ErreurServeur(e.code(), refus?.erreur ?: "inconnu", refus?.message ?: "Le serveur a répondu ${e.code()}."))
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
