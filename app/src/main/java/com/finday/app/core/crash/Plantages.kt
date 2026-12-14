package com.finday.app.core.crash

import android.content.Context
import android.os.Build
import com.finday.app.BuildConfig
import com.finday.app.core.log.Journal
import com.finday.app.core.prefs.Preferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Rapports de plantage facultatifs (FINDAY.md 11). Le gestionnaire écrit toujours le rapport
 * dans un fichier local au moment du plantage : à ce stade rien ne part, et la lecture du
 * réglage (DataStore) serait trop lourde dans un processus qui s'effondre. Le lancement suivant
 * décide : réglage actif, le fichier est envoyé puis effacé une fois accepté ; réglage
 * désactivé, le fichier est effacé sans être lu ni envoyé.
 */
object Plantages {
    private const val FICHIER = "plantage-rapport.json"
    private const val ROUTE = "https://unichat.unichat-server.workers.dev/api/finday-plantages"
    private const val DELAI_MS = 10_000

    /** Fichier du rapport, connu une fois [installer] appelé. */
    @Volatile
    private var fichierRapport: File? = null

    /** À appeler après Journal.init : le gestionnaire précédent (journal local) termine le travail. */
    fun installer(context: Context) {
        val fichier = File(context.filesDir, FICHIER)
        fichierRapport = fichier
        val avant = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { ecrire(fichier, e) }
            avant?.uncaughtException(t, e)
        }
    }

    /**
     * Exception rattrapée par la portée de l'application : le processus continue, mais le
     * rapport (même règle : jamais de message) aide à corriger la cause. Un rapport de vrai
     * plantage déjà en attente n'est pas écrasé, il est plus utile.
     */
    fun signaler(e: Throwable) {
        val fichier = fichierRapport ?: return
        runCatching { if (!fichier.exists()) ecrire(fichier, e) }
    }

    private fun ecrire(fichier: File, e: Throwable) {
        val corps = RapportPlantage.json(
            id = UUID.randomUUID().toString(),
            date = System.currentTimeMillis(),
            versionCode = BuildConfig.VERSION_CODE,
            versionNom = BuildConfig.VERSION_NAME,
            appareil = Build.MANUFACTURER + " " + Build.MODEL,
            android = Build.VERSION.SDK_INT,
            trace = RapportPlantage.trace(e),
        )
        fichier.writeText(corps, Charsets.UTF_8)
    }

    /** Au lancement : envoie le rapport en attente si l'utilisateur l'a autorisé, sinon l'efface. */
    suspend fun traiterAuLancement(context: Context, prefs: Preferences) = withContext(Dispatchers.IO) {
        val fichier = File(context.filesDir, FICHIER)
        if (!fichier.exists()) return@withContext
        if (!prefs.current().crashReports) {
            fichier.delete()
            return@withContext
        }
        val corps = runCatching { fichier.readText(Charsets.UTF_8) }.getOrNull() ?: return@withContext
        val code = runCatching { poster(corps) }.getOrNull()
        // Seul l'issue est journalisée, jamais la trace (CDC 17).
        if (code != null && RapportPlantage.effacerApres(code)) {
            fichier.delete()
            Journal.event("plantage_rapport", "envoye")
        } else {
            Journal.event("plantage_rapport", "conserve")
        }
    }

    private fun poster(corps: String): Int {
        val connexion = URL(ROUTE).openConnection() as HttpURLConnection
        try {
            connexion.requestMethod = "POST"
            connexion.connectTimeout = DELAI_MS
            connexion.readTimeout = DELAI_MS
            connexion.doOutput = true
            connexion.setRequestProperty("Content-Type", "application/json")
            connexion.outputStream.use { it.write(corps.toByteArray(Charsets.UTF_8)) }
            return connexion.responseCode
        } finally {
            connexion.disconnect()
        }
    }
}
