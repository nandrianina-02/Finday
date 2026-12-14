package com.finday.app.data.restauration

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.finday.app.app
import com.finday.app.core.log.Journal
import java.util.concurrent.TimeUnit

/**
 * Sauvegarde en ligne quotidienne, en Wi-Fi (réseau non facturé) et batterie
 * suffisante : une sauvegarde de plusieurs mégaoctets ne doit pas entamer le
 * forfait mobile. Le jeton Drive est redemandé à chaque passage ; s'il faut
 * de nouveau le consentement de la personne, rien ne s'affiche ici : l'échec
 * est noté et l'écran de réglages propose de réautoriser.
 */
class SauvegardeEnLigneWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!SauvegardeEnLigne.estActive(ctx)) return Result.success()
        // Sans compte Internet connecté, pas de discussions à sauvegarder ni de coffre pour les rouvrir :
        // la sauvegarde attend la reconnexion, sans rien signaler.
        if (!ctx.app.internet.connecte()) return Result.success()
        val acces = try {
            AutorisationDrive.demander(ctx)
        } catch (e: DriveIndisponible) {
            Journal.error("sauvegarde-en-ligne", e)
            return if (runAttemptCount < ESSAIS) Result.retry() else Result.success()
        }
        val jeton = when (acces) {
            is AccesDrive.Accorde -> acces.jeton
            is AccesDrive.AConfirmer -> {
                SauvegardeEnLigne.noterEchec(ctx, EchecSauvegarde.AUTORISATION)
                return Result.success()
            }
        }
        val issue = SauvegardeEnLigne.sauvegarder(ctx, jeton)
        // Seule une coupure réseau mérite un nouvel essai rapproché ; le reste attend le passage suivant.
        return if (issue is IssueSauvegarde.Echec && issue.raison == EchecSauvegarde.RESEAU && runAttemptCount < ESSAIS) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        private const val NOM = "sauvegarde-en-ligne"
        private const val ESSAIS = 3

        fun planifier(context: Context, active: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!active) {
                wm.cancelUniqueWork(NOM)
                return
            }
            val requete = PeriodicWorkRequestBuilder<SauvegardeEnLigneWorker>(1, TimeUnit.DAYS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .build()
            // KEEP : replanifier au démarrage ne doit pas repousser indéfiniment le prochain passage.
            wm.enqueueUniquePeriodicWork(NOM, ExistingPeriodicWorkPolicy.KEEP, requete)
        }

        /** Planification au démarrage, d'après l'état enregistré. */
        fun planifierAuDemarrage(context: Context) = planifier(context, SauvegardeEnLigne.estActive(context))
    }
}
