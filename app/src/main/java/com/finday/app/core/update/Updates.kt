package com.finday.app.core.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.finday.app.BuildConfig
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.core.system.Perms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Version publiée, lue dans la fiche version.json de la publication « test ». */
data class Release(val versionCode: Int, val versionName: String, val notes: String) {
    val isNewer: Boolean get() = versionCode > BuildConfig.VERSION_CODE
}

/**
 * Mise à jour intégrée, pour une application distribuée en fichier APK hors
 * magasin. C'est la seule connexion de Finday, et elle n'a lieu que si
 * l'utilisateur l'active ou appuie sur « Rechercher maintenant » (CDC 17) :
 * une simple lecture d'un fichier public sur GitHub, sans aucune donnée
 * envoyée (pas d'identifiant, pas de numéro, User-Agent générique).
 */
object Updates {

    private const val BASE = "https://github.com/nandrianina-02/Finday/releases/download/test/"
    private const val FICHE = BASE + "version.json"
    private const val TRAVAIL = "mise-a-jour"
    private const val CANAL = "mises_a_jour"
    private const val NOTIF_ID = 8
    private const val MEMOIRE = "mise_a_jour"

    private fun connexion(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Finday")
            useCaches = false
        }

    /** Lit la dernière version publiée ; null si le réseau ou la fiche est indisponible. */
    suspend fun fetch(context: Context): Release? = withContext(Dispatchers.IO) {
        runCatching {
            val c = connexion(FICHE)
            try {
                if (c.responseCode !in 200..299) return@runCatching null
                val texte = c.inputStream.bufferedReader().use { it.readText() }
                val j = JSONObject(texte)
                Release(j.getInt("versionCode"), j.optString("versionName"), j.optString("notes"))
            } finally {
                c.disconnect()
            }
        }.onFailure { Journal.event("mise-a-jour", "fiche illisible : ${it.javaClass.simpleName}") }
            .getOrNull()
            .also { context.app.prefs.setLastUpdateCheck(System.currentTimeMillis()) }
    }

    /** APK qui correspond à l'application installée : version de test ou version légère. */
    private fun apkName(context: Context): String =
        if (context.packageName.endsWith(".test")) "finday-test.apk" else "finday.apk"

    /**
     * Télécharge la nouvelle version dans le cache, en signalant la
     * progression (0 à 1, ou -1 si la taille est inconnue).
     */
    suspend fun download(context: Context, onProgress: (Float) -> Unit): File? = withContext(Dispatchers.IO) {
        val dossier = File(context.cacheDir, "maj").apply { mkdirs() }
        val cible = File(dossier, apkName(context))
        runCatching {
            dossier.listFiles()?.forEach { it.delete() }
            val c = connexion(BASE + apkName(context))
            try {
                if (c.responseCode !in 200..299) return@runCatching null
                val total = c.contentLengthLong
                var lu = 0L
                c.inputStream.use { entree ->
                    cible.outputStream().use { sortie ->
                        val tampon = ByteArray(64 * 1024)
                        var dernier = 0L
                        while (true) {
                            val n = entree.read(tampon)
                            if (n < 0) break
                            sortie.write(tampon, 0, n)
                            lu += n
                            val maintenant = System.currentTimeMillis()
                            if (maintenant - dernier > 120) {
                                dernier = maintenant
                                val p = if (total > 0) lu.toFloat() / total else -1f
                                withContext(Dispatchers.Main) { onProgress(p) }
                            }
                        }
                    }
                }
                if (total > 0 && lu != total) null else cible
            } finally {
                c.disconnect()
            }
        }.onFailure { Journal.event("mise-a-jour", "téléchargement interrompu : ${it.javaClass.simpleName}") }
            .getOrNull()
    }

    /** Android demande d'autoriser Finday à installer des applications (une seule fois). */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    /**
     * Ouvre l'installateur d'Android sur le fichier téléchargé. L'installation
     * reste un geste de l'utilisateur : Android affiche sa propre confirmation.
     */
    fun install(context: Context, apk: File): Boolean {
        if (!canInstall(context)) {
            openInstallPermission(context)
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fichiers", apk)
        return runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
    }

    /**
     * Vérification automatique au plus une fois par jour, seulement avec
     * réseau et si le réglage est actif. À appeler au démarrage et à chaque
     * changement du réglage.
     */
    fun schedule(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        // Version Google Play : c'est le Play Store qui met à jour.
        if (!enabled || !BuildConfig.MISE_A_JOUR_INTEGREE) {
            wm.cancelUniqueWork(TRAVAIL)
            return
        }
        val requete = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(TRAVAIL, ExistingPeriodicWorkPolicy.KEEP, requete)
    }

    /** Planification au démarrage, d'après le réglage enregistré. */
    suspend fun scheduleFromSettings(context: Context) {
        schedule(context, context.app.prefs.current().updateCheck)
    }

    /** Une notification par version : on ne relance pas l'utilisateur chaque jour pour la même. */
    internal fun notifyOnce(context: Context, r: Release) {
        val memoire = context.getSharedPreferences(MEMOIRE, Context.MODE_PRIVATE)
        if (memoire.getInt("notifiee", 0) >= r.versionCode) return
        if (!Perms.granted(context, Perms.NOTIFICATIONS) || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CANAL, context.getString(R.string.set_update_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val ouvrir = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, NOTIF_ID, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val n = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.set_update_available, r.versionName))
            .setContentText(r.notes.ifBlank { context.getString(R.string.set_update_notif_text) })
            .setStyle(NotificationCompat.BigTextStyle().bigText(r.notes.ifBlank { context.getString(R.string.set_update_notif_text) }))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply { ouvrir?.let { setContentIntent(it) } }
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIF_ID, n) }
        memoire.edit().putInt("notifiee", r.versionCode).apply()
    }
}

/** Vérification quotidienne en arrière-plan, uniquement si le réglage est actif. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!ctx.app.prefs.current().updateCheck) return Result.success()
        val r = Updates.fetch(ctx) ?: return Result.retry()
        if (r.isNewer) Updates.notifyOnce(ctx, r)
        return Result.success()
    }
}
