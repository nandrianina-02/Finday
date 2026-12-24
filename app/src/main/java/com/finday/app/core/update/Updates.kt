package com.finday.app.core.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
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
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Version publiée, lue dans la fiche version.json du canal suivi (« stable » ou « test »). */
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

    /**
     * Deux canaux de publication. « test » reçoit chaque construction réussie :
     * c'est là qu'une version est essayée avant d'être diffusée. « stable » ne reçoit une
     * version qu'une fois validée (workflow « Valider une version ») :
     * c'est le canal de tous les autres téléphones, qui ne voient plus passer
     * chaque construction.
     */
    private const val DEPOT = "https://github.com/nandrianina-02/Finday/releases/download/"
    private const val CANAL_STABLE = "stable"
    private const val CANAL_TEST = "test"
    private const val CLE_VERSIONS_TEST = "versions_test"
    private const val TRAVAIL = "mise-a-jour"
    private const val CANAL = com.finday.app.Channels.UPDATES
    private const val NOTIF_ID = com.finday.app.NotificationIds.UPDATE_AVAILABLE
    private const val MEMOIRE = "mise_a_jour"

    /**
     * Versions de test reçues : toujours pour l'application de test
     * (com.finday.app.test), sinon seulement si l'utilisateur l'a demandé.
     */
    fun versionsDeTest(context: Context): Boolean =
        context.packageName.endsWith(".test") ||
            context.getSharedPreferences(MEMOIRE, Context.MODE_PRIVATE).getBoolean(CLE_VERSIONS_TEST, false)

    fun setVersionsDeTest(context: Context, oui: Boolean) {
        context.getSharedPreferences(MEMOIRE, Context.MODE_PRIVATE).edit()
            .putBoolean(CLE_VERSIONS_TEST, oui)
            // La version retenue venait de l'autre canal : elle ne vaut plus.
            .remove("derniere_code").remove("derniere_nom").remove("derniere_notes")
            .apply()
    }

    private fun base(context: Context): String = DEPOT + (if (versionsDeTest(context)) CANAL_TEST else CANAL_STABLE) + "/"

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
            val c = connexion(base(context) + "version.json")
            try {
                if (c.responseCode !in 200..299) return@runCatching null
                val texte = c.inputStream.bufferedReader().use { it.readText() }
                val j = JSONObject(texte)
                Release(j.getInt("versionCode"), j.optString("versionName"), j.optString("notes")).also { r ->
                    // Gardée pour retrouver, sans réseau, une version déjà téléchargée mais pas installée.
                    context.getSharedPreferences(MEMOIRE, Context.MODE_PRIVATE).edit()
                        .putInt("derniere_code", r.versionCode)
                        .putString("derniere_nom", r.versionName)
                        .putString("derniere_notes", r.notes)
                        .apply()
                }
            } finally {
                c.disconnect()
            }
        }.onFailure { Journal.event("mise-a-jour", "fiche illisible : ${it.javaClass.simpleName}") }
            .getOrNull()
            // Seule une vérification aboutie compte : après un échec (réseau, fiche illisible),
            // la date de la dernière vérification ne doit pas faire croire que tout est à jour.
            ?.also { context.app.prefs.setLastUpdateCheck(System.currentTimeMillis()) }
    }

    /** APK qui correspond à l'application installée : version de test ou version légère. */
    private fun apkName(context: Context): String =
        if (context.packageName.endsWith(".test")) "finday-test.apk" else "finday.apk"

    /** Adresse directe de l'APK de ce canal : téléchargé par le navigateur, le fichier survit à une désinstallation. */
    fun lienTelechargement(context: Context): String = base(context) + apkName(context)

    /**
     * Vrai si l'APK téléchargé est signé par une autre clé que l'application installée.
     * Android refuserait de l'installer par-dessus : c'est le passage de la clé de test,
     * publique, à la clé de publication, qui impose une seule réinstallation. Faux si on
     * ne peut pas le savoir : l'installateur d'Android tranche alors lui-même.
     */
    fun signatureDifferente(context: Context, apk: File): Boolean = runCatching {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val drapeau = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val archive = empreintes(pm.getPackageArchiveInfo(apk.path, drapeau))
        val installee = empreintes(pm.getPackageInfo(context.packageName, drapeau))
        // L'historique de l'application installée compte : une rotation de clé reste une mise à jour.
        archive != null && installee != null && archive.intersect(installee).isEmpty()
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun empreintes(info: PackageInfo?): Set<String>? {
        if (info == null) return null
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            val s = info.signingInfo ?: return null
            if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory
        } else {
            info.signatures
        }
        if (signatures.isNullOrEmpty()) return null
        return signatures.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    private fun dossier(context: Context) = File(context.cacheDir, "maj").apply { mkdirs() }

    /** Un fichier par version : celui d'une version déjà téléchargée n'est jamais retéléchargé. */
    private fun fichier(context: Context, r: Release) = File(dossier(context), "finday-${r.versionCode}.apk")

    /**
     * APK de cette version déjà téléchargé et complet, ou null. Android le
     * relit : même paquet que l'application et même numéro de version, sinon
     * le fichier (tronqué, ou d'une autre version) ne compte pas.
     */
    fun apkPret(context: Context, r: Release): File? {
        val f = fichier(context, r)
        if (!f.isFile || f.length() == 0L) return null
        val info = runCatching { context.packageManager.getPackageArchiveInfo(f.path, 0) }.getOrNull() ?: return null
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        return f.takeIf { info.packageName == context.packageName && code == r.versionCode.toLong() }
    }

    /**
     * Télécharge la nouvelle version dans le cache, en signalant la
     * progression (0 à 1, ou -1 si la taille est inconnue). Déjà téléchargée :
     * rendue tout de suite. Interrompue : reprise là où elle s'était arrêtée
     * (en-tête Range), au lieu de tout recommencer sur une connexion lente.
     */
    suspend fun download(context: Context, r: Release, onProgress: (Float) -> Unit): File? = withContext(Dispatchers.IO) {
        apkPret(context, r)?.let { return@withContext it }
        val cible = fichier(context, r)
        val partiel = File(dossier(context), cible.name + ".part")
        runCatching {
            // Les fichiers des autres versions ne servent plus.
            dossier(context).listFiles()?.filter { it != partiel }?.forEach { it.delete() }
            val deja = if (partiel.isFile) partiel.length() else 0L
            val c = connexion(base(context) + apkName(context))
            if (deja > 0) c.setRequestProperty("Range", "bytes=$deja-")
            try {
                val code = c.responseCode
                // 416 : le morceau gardé n'est plus repris par le serveur (fichier complet resté sous
                // son nom provisoire, ou APK remplacé entre-temps). Sans l'effacer, chaque essai
                // redemanderait la même plage et la mise à jour resterait bloquée pour de bon.
                if (code == 416) partiel.delete()
                if (code !in 200..299) return@runCatching null
                // 206 : le serveur reprend ; 200 : il renvoie tout, on repart de zéro.
                val reprise = code == 206 && deja > 0
                val total = c.contentLengthLong.let { if (it > 0) it + (if (reprise) deja else 0L) else -1L }
                var lu = if (reprise) deja else 0L
                c.inputStream.use { entree ->
                    java.io.FileOutputStream(partiel, reprise).use { sortie ->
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
                if (total > 0 && lu != total) return@runCatching null
                cible.delete()
                if (!partiel.renameTo(cible)) return@runCatching null
                // Fichier complet mais illisible (fiche et APK de versions différentes) : on l'écarte.
                apkPret(context, r) ?: run {
                    cible.delete()
                    null
                }
            } finally {
                c.disconnect()
            }
        }.onFailure { Journal.event("mise-a-jour", "téléchargement interrompu : ${it.javaClass.simpleName}") }
            .getOrNull()
    }

    /** Dernière version publiée connue (lue à la dernière vérification), sans réseau. */
    fun derniereConnue(context: Context): Release? = runCatching {
        val m = context.getSharedPreferences(MEMOIRE, Context.MODE_PRIVATE)
        val code = m.getInt("derniere_code", 0)
        if (code == 0) null else Release(code, m.getString("derniere_nom", "").orEmpty(), m.getString("derniere_notes", "").orEmpty())
    }.getOrNull()

    /** Au démarrage : un APK d'une version déjà installée (ou plus ancienne) n'a plus d'usage. */
    fun nettoyer(context: Context) {
        runCatching {
            File(context.cacheDir, "maj").listFiles()?.forEach { f ->
                val code = Regex("finday-(\\d+)\\.apk").find(f.name)?.groupValues?.get(1)?.toIntOrNull()
                if (code != null && code <= BuildConfig.VERSION_CODE) f.delete()
            }
        }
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
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork(TRAVAIL, ExistingPeriodicWorkPolicy.UPDATE, requete)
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
