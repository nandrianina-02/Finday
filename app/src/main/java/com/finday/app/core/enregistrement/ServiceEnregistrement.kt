package com.finday.app.core.enregistrement

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.finday.app.Channels
import com.finday.app.NotificationIds
import com.finday.app.R
import com.finday.app.app
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Service de premier plan de type microphone pendant l'enregistrement d'un
 * appel téléphonique : sans lui, Android coupe l'accès au micro d'une
 * application dès que son écran n'est plus visible (Android 11 et plus). Il se
 * ferme dès que l'enregistrement s'arrête. L'appel Internet n'en a pas besoin :
 * son propre service de premier plan est déjà de type microphone.
 *
 * La notification ne contient ni nom ni numéro.
 */
class ServiceEnregistrement : Service() {

    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var suivi: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_ARRETER) app.enregistreur.arreter()
        // startForeground d'abord, quoi qu'il arrive : Android l'exige dans les secondes qui suivent le démarrage.
        val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
        try {
            ServiceCompat.startForeground(this, NotificationIds.RECORDING, notification(), type)
        } catch (e: Exception) {
            // Démarrage de premier plan refusé : l'enregistrement continue tant que l'écran d'appel est visible.
            stopSelf()
            return START_NOT_STICKY
        }
        if (suivi == null) {
            suivi = portee.launch {
                app.enregistreur.etat.collect { if (!it.actif) stopSelf() }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        portee.cancel()
        super.onDestroy()
    }

    private fun notification(): android.app.Notification {
        val arreter = PendingIntent.getService(
            this,
            2,
            Intent(this, ServiceEnregistrement::class.java).setAction(ACTION_ARRETER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, Channels.ONGOING_CALLS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.enreg_notif_titre))
            .setContentText(getString(R.string.enreg_notif_texte))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, getString(R.string.enreg_arreter), arreter)
            .build()
    }

    companion object {
        private const val ACTION_ARRETER = "com.finday.app.enregistrement.ARRETER"

        fun demarrer(contexte: Context) {
            runCatching { ContextCompat.startForegroundService(contexte, Intent(contexte, ServiceEnregistrement::class.java)) }
        }
    }
}
