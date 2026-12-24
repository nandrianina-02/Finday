package com.finday.app.appels

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.finday.app.Channels
import com.finday.app.NotificationIds
import com.finday.app.R
import com.finday.app.app
import com.finday.app.core.log.Journal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Service de premier plan pendant un appel Internet : sans lui, Android peut
 * couper le micro et le réseau dès que l'écran s'éteint.
 *
 * Type « phoneCall » (lot 2) : il est le seul à pouvoir démarrer application
 * fermée, quand un appel entrant sonne, car il ne demande pas le micro. Le
 * type « microphone » s'y ajoute dès que l'appel est accepté ou émis : Android
 * l'exige alors, et le micro est déjà autorisé à ce moment (l'écran d'appel est
 * visible). Si Android refuse le micro, le service reste en « phoneCall » seul.
 *
 * Pendant la sonnerie, sa notification est celle de l'appel entrant (plein
 * écran, Répondre, Refuser) ; ensuite, celle de l'appel en cours.
 */
class ServiceAppel : Service() {

    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var suivi: Job? = null
    private var eveilPrevu: Job? = null
    private var eveil: PowerManager.WakeLock? = null
    /** Notification publiée sans premier plan (refusé par Android) : à retirer à la fin du service. */
    private var publieeHorsPremierPlan = false
    /**
     * Dernier démarrage reçu. L'arrêt à la fin d'un appel passe par stopSelf(dernierDemarrage) :
     * si un nouvel appel a demandé le service entre-temps, son numéro de démarrage est plus
     * récent et Android garde le service, qui lui doit encore startForeground. Un stopSelf()
     * sans numéro l'aurait détruit avant, et Android aurait fait planter Finday
     * (ForegroundServiceDidNotStartInTimeException).
     */
    private var dernierDemarrage = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        dernierDemarrage = startId
        if (intent?.action == ACTION_RACCROCHER) {
            app.appels.raccrocher()
            return START_NOT_STICKY
        }
        afficher(app.appels.appel.value)
        // startForeground vient d'être appelé : un arrêt demandé pendant le démarrage peut
        // maintenant avoir lieu sans que le système reproche un premier plan jamais pris.
        // stopSelf(startId) et non stopSelf() : un nouvel appel démarré entre-temps garde son service.
        if (demarrageAbouti()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (suivi == null) {
            suivi = portee.launch {
                app.appels.appel.collect { a ->
                    if (a == null) {
                        // Un démarrage encore en route (nouvel appel) arrêtera ou gardera le service lui-même.
                        if (!demarrageEnCours()) stopSelf(dernierDemarrage)
                    } else {
                        afficher(a)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        surveillerEcran(sonne = false)
        portee.cancel()
        // Celle d'un service de premier plan part avec lui ; publiée à part, elle resterait affichée.
        if (publieeHorsPremierPlan) runCatching { NotificationManagerCompat.from(this).cancel(NotificationIds.INTERNET_CALL) }
        super.onDestroy()
    }

    /** Publie la notification de l'état courant en la gardant comme notification du service de premier plan. */
    private fun afficher(a: AppelInternet?) {
        val sonne = a != null && a.etat == EtatAppel.ENTRANT && !a.accepte
        val notification = if (sonne) NotificationsAppel.entrant(this, a!!) else enCours(a)
        if (passerAuPremierPlan(notification, typeService(avecMicro = !sonne))) {
            publieeHorsPremierPlan = false
        } else {
            // Android refuse le premier plan : l'appel continue tant que son écran est visible, et
            // le prochain changement d'état retente. La notification est publiée quand même, sinon
            // l'appel entrant sonnerait sans Répondre ni Refuser, et l'appel en cours sans Raccrocher.
            publieeHorsPremierPlan = publierSansPremierPlan(notification)
        }
        surveillerEcran(sonne)
    }

    /**
     * Le type complet d'abord, puis « phoneCall » seul : le micro peut ne pas être permis depuis
     * cet état (SecurityException), ou Android refuser ce type en arrière-plan
     * (ForegroundServiceStartNotAllowedException, une IllegalStateException). Le repli était
     * lui-même appelé hors de toute protection : refusé à son tour, il faisait planter Finday
     * en plein appel. Faux si les deux sont refusés.
     */
    private fun passerAuPremierPlan(notification: Notification, complet: Int): Boolean {
        for (type in listOf(complet, typeService(avecMicro = false)).distinct()) {
            try {
                ServiceCompat.startForeground(this, NotificationIds.INTERNET_CALL, notification, type)
                return true
            } catch (e: SecurityException) {
                Journal.error("appel_premier_plan", e)
            } catch (e: IllegalStateException) {
                Journal.error("appel_premier_plan", e)
            }
        }
        return false
    }

    // Permission vérifiée juste en dessous.
    @android.annotation.SuppressLint("MissingPermission")
    private fun publierSansPremierPlan(notification: Notification): Boolean {
        val nm = NotificationManagerCompat.from(this)
        val permise = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!permise || !nm.areNotificationsEnabled()) return false
        return runCatching { nm.notify(NotificationIds.INTERNET_CALL, notification) }.isSuccess
    }

    /**
     * Secours de l'écran verrouillé : la notification plein écran doit allumer l'écran,
     * mais Android 14 peut en retirer l'autorisation et certains constructeurs la bloquent.
     * Le téléphone sonnait alors écran noir. Si l'écran est toujours éteint peu après la
     * notification, il est allumé : l'écran verrouillé montre l'appel avec Répondre et
     * Refuser. Le délai laisse au plein écran sa chance (il décide à écran éteint).
     */
    private fun surveillerEcran(sonne: Boolean) {
        if (!sonne) {
            eveilPrevu?.cancel()
            eveilPrevu = null
            eveil?.takeIf { it.isHeld }?.release()
            eveil = null
            return
        }
        if (eveilPrevu != null || eveil != null) return
        eveilPrevu = portee.launch {
            delay(DELAI_SECOURS_ECRAN_MS)
            val pm = getSystemService(PowerManager::class.java) ?: return@launch
            if (pm.isInteractive) return@launch
            // Seule façon d'allumer l'écran depuis un service : dépréciée, mais toujours honorée.
            @Suppress("DEPRECATION")
            val niveau = PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP
            eveil = runCatching {
                pm.newWakeLock(niveau, "finday:appel-entrant").apply {
                    setReferenceCounted(false)
                    acquire(DELAI_ABSENCE_MS)
                }
            }.getOrNull()
        }
    }

    private fun typeService(avecMicro: Boolean): Int {
        if (Build.VERSION.SDK_INT < 30) return ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
        val micro = avecMicro &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        return if (micro) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        }
    }

    private fun enCours(a: AppelInternet?): Notification {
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
        private const val DELAI_SECOURS_ECRAN_MS = 1_500L

        private val verrou = Any()

        /**
         * Démarrages envoyés par startForegroundService dont onStartCommand n'est pas encore
         * passé : startForeground leur est encore dû. Un stopService à ce moment (appel terminé
         * aussitôt commencé) détruit le service avant qu'il ne l'appelle, et Android fait alors
         * planter Finday (ForegroundServiceDidNotStartInTimeException).
         */
        private var demarragesEnAttente = 0

        /** Arrêt demandé pendant un démarrage : le service s'arrête lui-même après startForeground. */
        private var arretDemande = false

        fun demarrer(contexte: Context) {
            synchronized(verrou) {
                val envoye = runCatching {
                    ContextCompat.startForegroundService(contexte, Intent(contexte, ServiceAppel::class.java))
                }.isSuccess
                if (envoye) {
                    demarragesEnAttente++
                    arretDemande = false
                }
            }
        }

        fun arreter(contexte: Context) {
            synchronized(verrou) {
                if (demarragesEnAttente > 0) {
                    arretDemande = true
                    return
                }
            }
            contexte.stopService(Intent(contexte, ServiceAppel::class.java))
        }

        /** Vrai tant qu'un démarrage demandé n'a pas encore appelé startForeground. */
        private fun demarrageEnCours(): Boolean = synchronized(verrou) { demarragesEnAttente > 0 }

        /** Un démarrage a abouti (startForeground appelé) ; vrai s'il faut maintenant s'arrêter. */
        private fun demarrageAbouti(): Boolean = synchronized(verrou) {
            if (demarragesEnAttente > 0) demarragesEnAttente--
            if (demarragesEnAttente == 0 && arretDemande) {
                arretDemande = false
                true
            } else {
                false
            }
        }
    }
}
