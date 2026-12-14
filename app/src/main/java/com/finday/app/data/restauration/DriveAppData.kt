package com.finday.app.data.restauration

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.concurrent.TimeUnit

/** La sauvegarde trouvée dans le dossier privé de Finday sur Drive. */
data class SauvegardeDistante(
    val id: String,
    /** Taille en octets du fichier chiffré. */
    val taille: Long,
    /** Date de la sauvegarde (horloge du téléphone qui l'a faite), 0 si inconnue. */
    val creeLe: Long,
    /** Modèle du téléphone d'origine, sans identifiant matériel. */
    val appareil: String,
    val messages: Int,
    /** Installation de Finday qui l'a déposée (identifiant tiré au hasard), vide si inconnue. */
    val installation: String = "",
    /**
     * Ce qui la chiffre : [DriveAppData.PROTECTION_CLE] (clé du coffre, code à
     * 6 chiffres) ou [DriveAppData.PROTECTION_CODE] ; vide pour une sauvegarde
     * déposée par une version antérieure au coffre, donc avec l'ancien code.
     */
    val protection: String = "",
)

/**
 * Drive a répondu par une erreur HTTP. Seuls le code et le mot-clé de la raison
 * donnée par Google (accessNotConfigured, insufficientPermissions...) sont gardés :
 * ils disent quoi corriger, et le corps de l'erreur ne contient aucune donnée
 * de la personne.
 */
class ErreurDrive(val code: Int, val raison: String = "") : Exception("drive-$code" + if (raison.isEmpty()) "" else "-$raison") {
    /** L'API Drive n'est pas activée dans le projet Google : un réglage de la console, pas un problème de compte. */
    val apiDesactivee: Boolean get() = raison in setOf("accessNotConfigured", "SERVICE_DISABLED")

    /** Jeton refusé ou insuffisant : un nouveau jeton (après consentement) peut suffire. */
    val autorisation: Boolean get() = !apiDesactivee && (code == 401 || code == 403)
}

/**
 * Le dossier appDataFolder de Drive, en REST simple : un seul fichier,
 * remplacé à chaque sauvegarde. La bibliothèque cliente Google pour Drive
 * pèserait plusieurs mégaoctets pour quatre requêtes ; OkHttp est déjà là.
 */
class DriveAppData(private val client: OkHttpClient = clientParDefaut) {

    suspend fun chercher(jeton: String): SauvegardeDistante? = withContext(Dispatchers.IO) {
        val url = "$API/files".toHttpUrl().newBuilder()
            .addQueryParameter("spaces", "appDataFolder")
            .addQueryParameter("q", "name = '$NOM_FICHIER' and trashed = false")
            .addQueryParameter("fields", "files(id,size,appProperties)")
            .addQueryParameter("orderBy", "modifiedTime desc")
            .addQueryParameter("pageSize", "10")
            .build()
        executer(Request.Builder().url(url).get(), jeton).use { r -> lireListe(r.body?.string().orEmpty()) }
    }

    /** Dépose [octets], en remplaçant [existant] s'il est donné ; rend la sauvegarde telle que Drive l'a rangée. */
    suspend fun deposer(
        jeton: String,
        octets: ByteArray,
        existant: String?,
        creeLe: Long,
        appareil: String,
        messages: Int,
        installation: String,
        protection: String,
    ): SauvegardeDistante = withContext(Dispatchers.IO) {
        val proprietes = metadonnees(creeLe, appareil, messages, installation, nouveau = existant == null, protection = protection)
        val corps = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(proprietes.toString().toRequestBody(JSON))
            .addPart(octets.toRequestBody(OCTETS))
            .build()
        val base = if (existant == null) "$UPLOAD/files" else "$UPLOAD/files/$existant"
        val url = base.toHttpUrl().newBuilder()
            .addQueryParameter("uploadType", "multipart")
            .addQueryParameter("fields", "id,size,appProperties")
            .build()
        val requete = Request.Builder().url(url).apply { if (existant == null) post(corps) else patch(corps) }
        executer(requete, jeton).use { r ->
            lireFichier(Json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject)
                ?: throw ErreurDrive(r.code)
        }
    }

    suspend fun telecharger(jeton: String, id: String): ByteArray = withContext(Dispatchers.IO) {
        val url = "$API/files/$id".toHttpUrl().newBuilder().addQueryParameter("alt", "media").build()
        executer(Request.Builder().url(url).get(), jeton).use { r -> r.body?.bytes() ?: throw ErreurDrive(r.code) }
    }

    suspend fun supprimer(jeton: String, id: String) = withContext(Dispatchers.IO) {
        executer(Request.Builder().url("$API/files/$id").delete(), jeton).close()
    }

    private fun executer(requete: Request.Builder, jeton: String): Response {
        val reponse = client.newCall(requete.header("Authorization", "Bearer $jeton").build()).execute()
        if (!reponse.isSuccessful) {
            val code = reponse.code
            val raison = runCatching { raisonErreur(reponse.body?.string().orEmpty()) }.getOrDefault("")
            reponse.close()
            throw ErreurDrive(code, raison)
        }
        return reponse
    }

    companion object {
        /**
         * Mot-clé de la raison d'une erreur Google : errors[0].reason, sinon
         * details[0].reason, sinon status. Réduit à des lettres et tirets bas.
         */
        fun raisonErreur(corps: String): String {
            val erreur = Json.parseToJsonElement(corps).jsonObject["error"]?.jsonObject ?: return ""
            fun premiere(cle: String) = (erreur[cle] as? JsonArray)?.firstOrNull()?.jsonObject?.get("reason")?.jsonPrimitive?.contentOrNull
            val brut = premiere("errors") ?: premiere("details") ?: erreur["status"]?.jsonPrimitive?.contentOrNull ?: return ""
            return brut.filter { it.isLetter() || it == '_' }.take(40)
        }

        const val NOM_FICHIER = "finday-discussions.fdy"

        /** Fichier chiffré par la clé du coffre de restauration (mode 3 de BackupCodec). */
        const val PROTECTION_CLE = "cle-v1"

        /** Fichier chiffré par l'ancien code de 20 caractères (mode 1). */
        const val PROTECTION_CODE = "code-v1"
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        private val JSON = "application/json; charset=UTF-8".toMediaType()
        private val OCTETS = "application/octet-stream".toMediaType()

        private val clientParDefaut by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                // Un envoi de plusieurs mégaoctets sur une connexion lente ne doit pas être coupé trop tôt.
                .writeTimeout(120, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .build()
        }

        /**
         * Métadonnées du fichier. Le dossier parent ne se donne qu'à la
         * création : Drive refuse « parents » dans une mise à jour. Les
         * propriétés ne contiennent rien du contenu, seulement de quoi
         * présenter la sauvegarde avant de demander le code, et dire lequel
         * demander. Drive fusionne les propriétés d'une mise à jour avec les
         * anciennes : « protection » est donc toujours écrite, sans quoi un
         * fichier repassé à l'ancien code garderait l'indicateur du nouveau.
         */
        fun metadonnees(
            creeLe: Long,
            appareil: String,
            messages: Int,
            installation: String,
            nouveau: Boolean,
            protection: String = PROTECTION_CODE,
        ): JsonObject = buildJsonObject {
            if (nouveau) {
                put("name", NOM_FICHIER)
                put("parents", buildJsonArray { add(JsonPrimitive("appDataFolder")) })
            }
            put("mimeType", "application/octet-stream")
            put(
                "appProperties",
                buildJsonObject {
                    put("creeLe", creeLe.toString())
                    // Drive limite une propriété à 124 octets, clé comprise.
                    put("appareil", appareil.take(60))
                    put("messages", messages.toString())
                    put("installation", installation)
                    put("protection", protection)
                },
            )
        }

        /** La plus récente des sauvegardes listées, ou null si le dossier n'en contient pas. */
        fun lireListe(corps: String): SauvegardeDistante? {
            if (corps.isBlank()) return null
            val fichiers = Json.parseToJsonElement(corps).jsonObject["files"] as? JsonArray ?: return null
            return fichiers.mapNotNull { (it as? JsonObject)?.let(::lireFichier) }.firstOrNull()
        }

        fun lireFichier(o: JsonObject): SauvegardeDistante? {
            val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return null
            val proprietes = o["appProperties"] as? JsonObject
            fun propriete(nom: String) = proprietes?.get(nom)?.jsonPrimitive?.contentOrNull
            return SauvegardeDistante(
                id = id,
                // Drive rend la taille sous forme de texte (entier 64 bits).
                taille = o["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
                creeLe = propriete("creeLe")?.toLongOrNull() ?: 0L,
                appareil = propriete("appareil").orEmpty(),
                messages = propriete("messages")?.toIntOrNull() ?: 0,
                installation = propriete("installation").orEmpty(),
                protection = propriete("protection").orEmpty(),
            )
        }
    }
}
