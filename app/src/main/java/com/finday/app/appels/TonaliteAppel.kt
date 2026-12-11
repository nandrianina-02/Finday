package com.finday.app.appels

import android.media.AudioManager
import android.media.ToneGenerator

/** Signal sonore court de fin d'un appel sortant qui n'a pas abouti. */
enum class SignalFin { OCCUPE, INJOIGNABLE }

/**
 * Tonalités de l'appelant pour un appel Internet sortant : le retour d'appel
 * pendant que le téléphone du correspondant sonne, comme sur un appel
 * téléphonique, puis un signal court si la ligne est occupée ou le
 * correspondant injoignable. Jouées sur le flux d'appel : elles suivent
 * l'écouteur ou le haut-parleur choisi, et le volume d'appel.
 */
class TonaliteAppel {
    private var generateur: ToneGenerator? = null

    private fun generateur(): ToneGenerator? =
        generateur ?: runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, VOLUME) }.getOrNull()?.also { generateur = it }

    /** Retour d'appel : la cadence normalisée (une seconde de son, puis silence) se répète jusqu'à [arreter]. */
    fun retourAppel() {
        runCatching { generateur()?.startTone(ToneGenerator.TONE_SUP_RINGTONE) }
    }

    /** Signal de fin : quelques bips, puis le générateur se libère tout seul. */
    fun signaler(signal: SignalFin) {
        val g = generateur() ?: return
        val tonalite = when (signal) {
            SignalFin.OCCUPE -> ToneGenerator.TONE_SUP_BUSY
            SignalFin.INJOIGNABLE -> ToneGenerator.TONE_SUP_CONGESTION
        }
        runCatching {
            g.stopTone()
            g.startTone(tonalite, DUREE_SIGNAL_MS)
        }
    }

    fun arreter() {
        runCatching { generateur?.stopTone() }
    }

    /** Libère le générateur ; un appel suivant en recrée un. */
    fun liberer() {
        runCatching { generateur?.release() }
        generateur = null
    }

    private companion object {
        const val VOLUME = 70
        const val DUREE_SIGNAL_MS = 2_000
    }
}
