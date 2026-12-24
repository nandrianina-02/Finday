package com.finday.app.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.finday.app.Channels
import com.finday.app.NotificationIds
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.core.system.Perms
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Sauvegarde automatique dans un dossier choisi par l'utilisateur (CDC 16.1),
 * sans réseau : le fichier reste sur le téléphone, la carte SD ou la clé USB
 * désignée. Seules les trois sauvegardes automatiques les plus récentes sont
 * gardées, pour ne pas remplir le stockage. Sans mot de passe : le dossier
 * est celui de l'utilisateur, qui peut chiffrer une sauvegarde manuelle.
 */
class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val s = ctx.app.prefs.current()
        if (s.autoBackupDays <= 0 || s.autoBackupFolder.isBlank()) return Result.success()
        val arbre = Uri.parse(s.autoBackupFolder)
        val dossier = runCatching {
            DocumentsContract.buildDocumentUriUsingTree(arbre, DocumentsContract.getTreeDocumentId(arbre))
        }.getOrNull()
        if (dossier == null) {
            echec(ctx)
            return Result.success()
        }
        val nom = "${PREFIXE}${LocalDate.now()}.fdy"
        var cree: Uri? = null
        return runCatching {
            // Une sauvegarde du même jour est remplacée plutôt que doublée.
            enfants(ctx, arbre).filter { it.second == nom }.forEach { DocumentsContract.deleteDocument(ctx.contentResolver, it.first) }
            val fichier = DocumentsContract.createDocument(ctx.contentResolver, dossier, "application/octet-stream", nom)
                ?: error("création refusée")
            cree = fichier
            BackupManager(ctx).export(fichier, BackupOptions(sms = true, calls = true, settings = true, mms = true, internet = true), null) { }
            nettoyer(ctx, arbre)
            Result.success()
        }.getOrElse {
            Journal.error("sauvegarde-auto", it)
            // Un fichier à moitié écrit compterait parmi les trois gardés et pousserait
            // dehors, au prochain passage réussi, une sauvegarde complète plus ancienne.
            cree?.let { f -> runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, f) } }
            echec(ctx)
            Result.success()
        }
    }

    /** Fichiers du dossier choisi : (URI du document, nom affiché). */
    private fun enfants(ctx: Context, arbre: Uri): List<Pair<Uri, String>> {
        val liste = DocumentsContract.buildChildDocumentsUriUsingTree(arbre, DocumentsContract.getTreeDocumentId(arbre))
        return ctx.contentResolver.query(
            liste,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val nom = c.getString(1) ?: continue
                    add(DocumentsContract.buildDocumentUriUsingTree(arbre, id) to nom)
                }
            }
        }.orEmpty()
    }

    /** Garde les trois sauvegardes automatiques les plus récentes (le nom porte la date). */
    private fun nettoyer(ctx: Context, arbre: Uri) {
        enfants(ctx, arbre)
            .filter { it.second.startsWith(PREFIXE) && it.second.endsWith(".fdy") }
            .sortedByDescending { it.second }
            .drop(GARDER)
            .forEach { runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, it.first) } }
    }

    private fun echec(ctx: Context) {
        if (!Perms.granted(ctx, Perms.NOTIFICATIONS) || !NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return
        val ouvrir = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let {
            android.app.PendingIntent.getActivity(
                ctx, 51, it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        val n = NotificationCompat.Builder(ctx, Channels.BACKUP)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(ctx.getString(R.string.backup_auto_failed_title))
            .setContentText(ctx.getString(R.string.backup_auto_failed_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(ctx.getString(R.string.backup_auto_failed_text)))
            .setAutoCancel(true)
            .apply { ouvrir?.let { setContentIntent(it) } }
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(NotificationIds.BACKUP, n) }
    }

    companion object {
        private const val NOM = "sauvegarde-auto"
        private const val PREFIXE = "finday-auto-"
        private const val GARDER = 3

        /** Planifie ou annule la sauvegarde automatique selon le réglage ; à appeler au démarrage. */
        fun schedule(context: Context, days: Int, folder: String) {
            val wm = WorkManager.getInstance(context)
            if (days <= 0 || folder.isBlank()) {
                wm.cancelUniqueWork(NOM)
                return
            }
            val requete = PeriodicWorkRequestBuilder<AutoBackupWorker>(days.toLong(), TimeUnit.DAYS)
                .setConstraints(androidx.work.Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            wm.enqueueUniquePeriodicWork(NOM, ExistingPeriodicWorkPolicy.UPDATE, requete)
        }

        /** Planification au démarrage, d'après les réglages enregistrés. */
        suspend fun scheduleFromSettings(context: Context) {
            val s = context.app.prefs.current()
            schedule(context, s.autoBackupDays, s.autoBackupFolder)
        }
    }
}
