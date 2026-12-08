package com.finday.app.appels

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build

/**
 * Mode audio d'un appel Internet : MODE_IN_COMMUNICATION règle l'annulation
 * d'écho et le routage comme pour un appel de téléphone. L'état précédent est
 * rendu à la fin pour ne pas laisser le téléphone en mode communication.
 */
class AudioAppel(contexte: Context) {
    private val audio = contexte.applicationContext.getSystemService(AudioManager::class.java)
    private var modeAvant = AudioManager.MODE_NORMAL
    private var focus: AudioFocusRequest? = null
    private var actif = false

    fun commencer() {
        if (actif || audio == null) return
        actif = true
        modeAvant = audio.mode
        val demande = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener { }
            .build()
        focus = demande
        audio.requestAudioFocus(demande)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        hautParleur(false)
    }

    /** Haut-parleur ou écouteur ; depuis Android 12 le choix passe par l'appareil de communication. */
    @Suppress("DEPRECATION")
    fun hautParleur(actif: Boolean) {
        val a = audio ?: return
        if (Build.VERSION.SDK_INT >= 31) {
            val voulu = if (actif) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            val appareil = a.availableCommunicationDevices.firstOrNull { it.type == voulu }
            if (appareil != null) a.setCommunicationDevice(appareil) else a.clearCommunicationDevice()
        } else {
            a.isSpeakerphoneOn = actif
        }
    }

    @Suppress("DEPRECATION")
    fun terminer() {
        val a = audio ?: return
        if (!actif) return
        actif = false
        if (Build.VERSION.SDK_INT >= 31) a.clearCommunicationDevice() else a.isSpeakerphoneOn = false
        a.mode = modeAvant
        focus?.let { a.abandonAudioFocusRequest(it) }
        focus = null
    }
}
