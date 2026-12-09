package com.finday.app.core.enregistrement

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Octets PCM 16 bits petit-boutiste vers échantillons ; un octet isolé en fin de tampon est ignoré. */
fun pcm16(octets: ByteArray, longueur: Int = octets.size): ShortArray {
    val n = minOf(longueur, octets.size) / 2
    val sortie = ShortArray(n)
    ByteBuffer.wrap(octets, 0, n * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(sortie)
    return sortie
}

/**
 * Pont entre les rappels audio de libwebrtc, qui tournent sur des fils natifs,
 * et l'enregistrement d'un appel Internet. Tant que [melangeur] est nul, les
 * rappels ne font rien : l'écoute n'a pas de coût hors enregistrement.
 *
 * `stream-webrtc-android` 1.3.10 ne propose pas de rappel de lecture sur
 * `JavaAudioDeviceModule` : le son reçu est pris par un `AudioTrackSink` posé
 * sur la piste distante, le micro par `setSamplesReadyCallback`.
 */
object CaptureInternet {
    @Volatile
    var melangeur: MelangeurPcm? = null

    /** Micro coupé par la personne : la piste n'envoie plus rien, le fichier non plus (du silence, pour garder la synchronisation). */
    @Volatile
    var microCoupe = false

    /** Échantillons du micro local, entrelacés. */
    fun micro(octets: ByteArray, taux: Int, canaux: Int) {
        val m = melangeur ?: return
        val pcm = pcm16(octets)
        m.ajouter(SourcePcm.MICRO, if (microCoupe) ShortArray(pcm.size) else pcm, taux, canaux)
    }

    /** Son décodé du correspondant ; le tampon natif n'est valable que pendant l'appel, il est copié ici. */
    fun recu(donnees: ByteBuffer, taux: Int, canaux: Int, trames: Int) {
        val m = melangeur ?: return
        val octets = ByteArray(minOf(donnees.remaining(), trames * canaux * 2))
        donnees.duplicate().get(octets)
        m.ajouter(SourcePcm.RECU, pcm16(octets), taux, canaux)
    }
}
