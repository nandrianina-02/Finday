package com.finday.app.core.enregistrement

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Encode du PCM 16 bits mono en AAC-LC dans un conteneur MPEG-4 (.m4a). Sert à
 * l'appel Internet, dont le mélange des deux voix n'existe que dans Finday ;
 * l'appel téléphonique, lui, passe par MediaRecorder.
 */
class EncodeurAac(private val fichier: File, private val taux: Int = TAUX_CIBLE) {
    private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private val muxer: MediaMuxer
    private val infos = MediaCodec.BufferInfo()
    private var piste = -1
    private var demarre = false
    private var echantillons = 0L
    private var termine = false

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, taux, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, DEBIT_BITS)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, TAILLE_BLOC)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        muxer = MediaMuxer(fichier.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    /** Envoie des échantillons à l'encodeur ; lève une exception si le disque ou le codec échoue. */
    fun ecrire(pcm: ShortArray) {
        if (termine || pcm.isEmpty()) return
        val octets = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        octets.asShortBuffer().put(pcm)
        var offset = 0
        val total = pcm.size * 2
        while (offset < total) {
            val index = codec.dequeueInputBuffer(TEMPS_ATTENTE_US)
            if (index < 0) {
                vider(fin = false)
                continue
            }
            val tampon = codec.getInputBuffer(index) ?: continue
            tampon.clear()
            val n = minOf(tampon.remaining(), total - offset, TAILLE_BLOC)
            tampon.put(octets.array(), offset, n)
            codec.queueInputBuffer(index, 0, n, echantillons * 1_000_000L / taux, 0)
            echantillons += n / 2
            offset += n
            vider(fin = false)
        }
    }

    /**
     * Ferme le fichier. Faux s'il ne contient rien d'exploitable (aucun son
     * livré) : l'appelant supprime alors le fichier.
     */
    fun terminer(): Boolean {
        if (termine) return false
        termine = true
        var ok = false
        try {
            var envoye = false
            var essais = 0
            while (!envoye && essais < 50) {
                val index = codec.dequeueInputBuffer(TEMPS_ATTENTE_US)
                if (index >= 0) {
                    codec.queueInputBuffer(index, 0, 0, echantillons * 1_000_000L / taux, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    envoye = true
                } else {
                    vider(fin = false)
                    essais++
                }
            }
            vider(fin = true)
            ok = demarre
        } catch (e: Exception) {
            ok = false
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { if (demarre) muxer.stop() }
            runCatching { muxer.release() }
        }
        return ok
    }

    /** Vide les sorties disponibles dans le fichier ; avec [fin], attend la marque de fin de flux. */
    private fun vider(fin: Boolean) {
        var attentes = 0
        while (true) {
            val index = codec.dequeueOutputBuffer(infos, if (fin) TEMPS_ATTENTE_US else 0L)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!fin || ++attentes > 100) return
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!demarre) {
                        piste = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        demarre = true
                    }
                }
                index >= 0 -> {
                    val tampon = codec.getOutputBuffer(index)
                    val config = infos.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (tampon != null && infos.size > 0 && !config && demarre) {
                        tampon.position(infos.offset)
                        tampon.limit(infos.offset + infos.size)
                        muxer.writeSampleData(piste, tampon, infos)
                    }
                    val derniere = infos.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(index, false)
                    if (derniere) return
                }
            }
        }
    }

    private companion object {
        const val DEBIT_BITS = 40_000
        const val TAILLE_BLOC = 8192
        const val TEMPS_ATTENTE_US = 10_000L
    }
}
