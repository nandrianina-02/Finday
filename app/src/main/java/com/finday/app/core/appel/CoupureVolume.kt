package com.finday.app.core.appel

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.core.content.ContextCompat

/**
 * Coupe la sonnerie d'un appel entrant au premier appui sur une touche de volume,
 * comme sur les téléphones courants : la sonnerie et la vibration s'arrêtent,
 * l'appel continue de s'afficher et peut être pris.
 *
 * Finday joue lui-même ses sonneries (appel SIM : IN_CALL_SERVICE_RINGING ;
 * appel Internet : SonnerieAppel). Android ne sait donc pas les couper : un
 * appui sur le volume modifiait seulement le volume, ou rien. Trois voies, parce
 * qu'aucune ne couvre tous les cas :
 *  - l'écran d'appel au premier plan reçoit la touche (voir [estToucheVolume]) ;
 *  - application en arrière-plan ou écran verrouillé : une session média active
 *    pendant la sonnerie, en lecture « distante », reçoit les touches de volume
 *    à la place du flux sonnerie (c'est la session que le système choisit quand
 *    elle est en lecture). Elle ne change aucun volume réel ;
 *  - en dernier recours, le changement du volume de la sonnerie (diffusion
 *    VOLUME_CHANGED_ACTION) : si une autre application tient la session média,
 *    l'appui atteint quand même le flux sonnerie.
 * Pour un appel SIM, Android appelle aussi InCallService.onSilenceRinger quand il
 * intercepte la touche lui-même (téléphone qui sonne, au sens de Telecom).
 *
 * Tout est libéré dès la fin de la sonnerie : en communication, les touches
 * règlent de nouveau le volume de l'appel.
 */
class CoupureVolume(private val contexte: Context, private val surAppui: () -> Unit) {
    private val principal = Handler(Looper.getMainLooper())
    private var session: MediaSession? = null
    private var recepteur: BroadcastReceiver? = null
    @Volatile
    private var armee = false

    /** À appeler quand la sonnerie démarre. Sans effet si déjà armée. */
    fun armer() {
        principal.post {
            if (armee) return@post
            armee = true
            ouvrirSession()
            ecouterVolume()
        }
    }

    /** À appeler quand la sonnerie s'arrête, quelle qu'en soit la raison. */
    fun liberer() {
        principal.post {
            if (!armee) return@post
            armee = false
            runCatching {
                session?.isActive = false
                session?.release()
            }
            session = null
            recepteur?.let { r -> runCatching { contexte.unregisterReceiver(r) } }
            recepteur = null
        }
    }

    private fun declencher() {
        if (!armee) return
        // Un seul appui suffit : la suite des touches règle de nouveau le volume normalement.
        liberer()
        surAppui()
    }

    private fun ouvrirSession() {
        runCatching {
            val s = MediaSession(contexte, "finday-sonnerie")
            // Sans rappel attaché, la session ne transmet pas les réglages de volume au fournisseur.
            s.setCallback(object : MediaSession.Callback() {}, principal)
            s.setPlaybackToRemote(object : VolumeProvider(VOLUME_CONTROL_RELATIVE, 100, 50) {
                override fun onAdjustVolume(direction: Int) {
                    principal.post { declencher() }
                }
            })
            // « En lecture » : c'est la session que le système retient pour les touches de volume.
            s.setPlaybackState(
                PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0L, 1f).build(),
            )
            s.isActive = true
            session = s
        }
    }

    private fun ecouterVolume() {
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getIntExtra(EXTRA_FLUX, -1) == AudioManager.STREAM_RING) declencher()
            }
        }
        runCatching {
            ContextCompat.registerReceiver(contexte, r, IntentFilter(ACTION_VOLUME), ContextCompat.RECEIVER_NOT_EXPORTED)
            recepteur = r
        }
    }

    companion object {
        /** Diffusion du système à chaque changement de volume (non documentée mais stable depuis Android 4). */
        private const val ACTION_VOLUME = "android.media.VOLUME_CHANGED_ACTION"
        private const val EXTRA_FLUX = "android.media.EXTRA_VOLUME_STREAM_TYPE"

        /** Touches qui coupent la sonnerie quand l'écran d'appel est au premier plan. */
        fun estToucheVolume(code: Int): Boolean =
            code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE
    }
}
