package com.finday.app.appels

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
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
 * Service de premier plan pendant un appel Internet : sans lui, Android peut
 * couper le micro et le réseau dès que l'écran s'éteint. Type « microphone »
 * (et non « phoneCall », réservé aux applications qui déclarent MANAGE_OWN_CALLS
 * via Telecom, prévu au lot 2). Il ne démarre qu'une fois le micro autorisé,
 * application visible : c'est la condition d'Android pour ce type.
 */
class ServiceAppel : Service() {

    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var suivi: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_RACCROCHER) {
            app.appels.raccrocher()
            return START_NOT_STICKY
        }
        val appel = app.appels.appel.value
        ServiceCompat.startForeground(
            this,
            NotificationIds.INTERNET_CALL,
            notification(appel),
            if (android.os.Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST,
        )
        if (suivi == null) {
            suivi = portee.launch {
                app.appels.appel.collect { a ->
                    if (a == null) {
                        stopSelf()
                    } else {
                        getSystemService(android.app.NotificationManager::class.java)?.notify(NotificationIds.INTERNET_CALL, notification(a))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        portee.cancel()
        super.onDestroy()
    }

    private fun notification(a: AppelInternet?): Notification {
        val ouvrir = PendingIntent.getActivity(
            this,
            0,
            Intent(this, AppelActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val raccrocher = PendingIntent.getService(
            this,
            1,
            Intent(this, ServiceAppel::class.java).setAction(ACTION_RACCROCHER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(this, Channels.ONGOING_CALLS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(a?.nom ?: getString(R.string.appel_titre))
            .setContentText(getString(if (a?.connecteLe != null) R.string.appel_notif_en_cours else R.string.appel_notif_connexion))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(ouvrir)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(0, getString(R.string.appel_raccrocher), raccrocher)
        a?.connecteLe?.let { b.setUsesChronometer(true).setWhen(it).setShowWhen(true) }
        return b.build()
    }

    companion object {
        private const val ACTION_RACCROCHER = "com.finday.app.appels.RACCROCHER"

        fun demarrer(contexte: Context) {
            runCatching { ContextCompat.startForegroundService(contexte, Intent(contexte, ServiceAppel::class.java)) }
        }

        fun arreter(contexte: Context) {
            contexte.stopService(Intent(contexte, ServiceAppel::class.java))
        }
    }
}
