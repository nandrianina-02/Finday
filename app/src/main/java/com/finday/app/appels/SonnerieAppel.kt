package com.finday.app.appels

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** Ce que le mode du téléphone permet pour un appel entrant. */
enum class ModeSonnerie { SONNER, VIBRER, SILENCE }

/**
 * Respect du mode du téléphone et de « Ne pas déranger » (CDC 4 bis), comme pour
 * les appels téléphoniques : silencieux = rien, vibreur = vibration seule.
 * Android ne dit pas quels contacts le mode prioritaire laisse passer : un
 * appel Internet y reste silencieux, la notification s'affiche quand même.
 */
fun modeSonnerie(ringerMode: Int, filtreInterruption: Int): ModeSonnerie {
    val bloque = when (filtreInterruption) {
        NotificationManager.INTERRUPTION_FILTER_NONE,
        NotificationManager.INTERRUPTION_FILTER_ALARMS,
        NotificationManager.INTERRUPTION_FILTER_PRIORITY -> true
        else -> false
    }
    if (bloque) return ModeSonnerie.SILENCE
    return when (ringerMode) {
        AudioManager.RINGER_MODE_SILENT -> ModeSonnerie.SILENCE
        AudioManager.RINGER_MODE_VIBRATE -> ModeSonnerie.VIBRER
        else -> ModeSonnerie.SONNER
    }
}

/**
 * Sonnerie d'un appel Internet entrant : jouée par l'application, pas par le
 * canal de la notification, pour qu'elle s'arrête à l'instant où l'appel est
 * accepté, refusé, annulé ou expiré, sans dépendre de ce qu'Android fait d'un
 * son de notification lors d'une mise à jour.
 */
class SonnerieAppel(private val contexte: Context) {
    private var sonnerie: Ringtone? = null
    private var vibreur: Vibrator? = null

    fun demarrer() {
        if (sonnerie != null || vibreur != null) return
        val audio = contexte.getSystemService(AudioManager::class.java) ?: return
        val filtre = contexte.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
            ?: NotificationManager.INTERRUPTION_FILTER_ALL
        when (modeSonnerie(audio.ringerMode, filtre)) {
            ModeSonnerie.SILENCE -> Unit
            ModeSonnerie.VIBRER -> vibrer()
            ModeSonnerie.SONNER -> {
                jouer()
                vibrer()
            }
        }
    }

    private fun jouer() {
        runCatching {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(contexte, RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val son = RingtoneManager.getRingtone(contexte, uri) ?: return
            son.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            if (Build.VERSION.SDK_INT >= 28) son.isLooping = true
            son.play()
            sonnerie = son
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrer() {
        val v = if (Build.VERSION.SDK_INT >= 31) {
            contexte.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            contexte.getSystemService(Vibrator::class.java)
        } ?: return
        if (!v.hasVibrator()) return
        val attributs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
        runCatching { v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 900, 900), 0), attributs) }
        vibreur = v
    }

    fun arreter() {
        runCatching { sonnerie?.stop() }
        sonnerie = null
        runCatching { vibreur?.cancel() }
        vibreur = null
    }
}
