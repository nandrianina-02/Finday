package com.finday.app.appels

import android.content.Context
import com.finday.app.core.enregistrement.CaptureInternet
import kotlinx.coroutines.suspendCancellableCoroutine
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.AudioTrackSink
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Ce que le moteur remonte au gestionnaire d'appel. */
interface EcouteurMoteur {
    fun candidatLocal(candidat: CandidatIce)
    fun mediaEtabli()
    /** ICE `FAILED` : la liaison est morte. */
    fun connexionPerdue()
    /** ICE `DISCONNECTED` : souvent passager, la voix peut revenir sans rien faire. */
    fun liaisonInstable()
}

/**
 * Une PeerConnection voix seule (Opus). Aucun SDP ni candidat n'est
 * journalisé : ils portent des adresses IP et l'empreinte du certificat.
 */
class MoteurAudio(
    contexte: Context,
    serveurs: List<ServeurIce>,
    private val ecouteur: EcouteurMoteur,
) {
    private val fabrique = obtenirFabrique(contexte.applicationContext)
    private var source: AudioSource? = null
    private var piste: AudioTrack? = null
    private var distanteVue = false
    private var pisteDistante: AudioTrack? = null
    private val puitsRecu = AudioTrackSink { donnees, _, taux, canaux, trames, _ ->
        CaptureInternet.recu(donnees, taux, canaux, trames)
    }
    private val enAttente = mutableListOf<IceCandidate>()
    @Volatile
    private var ferme = false

    /** Une offre locale est posée et attend sa réponse : un redémarrage ICE croisé se règle selon cet état (lot 3). */
    @Volatile
    var offreLocaleEnAttente = false
        private set

    // Gardés pour le code de vérification (empreintes DTLS) ; jamais journalisés.
    @Volatile
    private var sdpLocal: String? = null
    @Volatile
    private var sdpDistant: String? = null

    private val pc: PeerConnection = run {
        val ice = serveurs.map { s ->
            PeerConnection.IceServer.builder(s.urls).apply {
                s.username?.let { setUsername(it) }
                s.credential?.let { setPassword(it) }
            }.createIceServer()
        }
        val config = PeerConnection.RTCConfiguration(ice).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        fabrique.createPeerConnection(config, observateur())
            ?: throw IllegalStateException("PeerConnection indisponible")
    }

    init {
        val s = fabrique.createAudioSource(MediaConstraints())
        val p = fabrique.createAudioTrack("finday-voix", s)
        source = s
        piste = p
        CaptureInternet.microCoupe = false
        pc.addTrack(p, listOf("finday"))
    }

    private fun observateur() = object : PeerConnection.Observer {
        override fun onSignalingChange(etat: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(etat: PeerConnection.IceConnectionState?) {
            if (ferme) return
            when (etat) {
                PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> ecouteur.mediaEtabli()
                PeerConnection.IceConnectionState.FAILED -> ecouteur.connexionPerdue()
                PeerConnection.IceConnectionState.DISCONNECTED -> ecouteur.liaisonInstable()
                else -> {}
            }
        }
        override fun onIceConnectionReceivingChange(recoit: Boolean) {}
        override fun onIceGatheringChange(etat: PeerConnection.IceGatheringState?) {}
        override fun onIceCandidate(c: IceCandidate) {
            if (!ferme) ecouteur.candidatLocal(CandidatIce(c.sdpMid, c.sdpMLineIndex, c.sdp))
        }
        override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
        override fun onAddStream(flux: MediaStream?) {}
        override fun onRemoveStream(flux: MediaStream?) {}
        override fun onDataChannel(canal: DataChannel?) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(r: RtpReceiver?, flux: Array<out MediaStream>?) {
            // Son du correspondant, pour l'enregistrement d'appel : le puits ne fait rien tant qu'aucun enregistrement n'est lancé.
            val distante = r?.track() as? AudioTrack ?: return
            if (ferme || pisteDistante != null) return
            runCatching {
                distante.addSink(puitsRecu)
                pisteDistante = distante
            }
        }
    }

    /**
     * Offre locale, prête à être envoyée ; le SDP est ajusté pour Opus avant d'être posé.
     * Avec [redemarrageIce], les identifiants ICE changent : les deux côtés
     * cherchent de nouveaux chemins sans toucher à la session DTLS (lot 3).
     */
    suspend fun creerOffre(redemarrageIce: Boolean = false): String {
        val contraintes = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            if (redemarrageIce) mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
        }
        val brute = creer { pc.createOffer(it, contraintes) }
        val sdp = reglerOpus(brute.description)
        poser(local = true, SessionDescription(SessionDescription.Type.OFFER, sdp))
        offreLocaleEnAttente = true
        return sdp
    }

    /** Retire l'offre locale en attente (retour en arrière) : l'offre du correspondant l'emporte. */
    suspend fun annulerOffreLocale() {
        if (!offreLocaleEnAttente) return
        offreLocaleEnAttente = false
        poser(local = true, SessionDescription(SessionDescription.Type.ROLLBACK, ""))
    }

    /** Pose l'offre distante et rend la réponse locale. */
    suspend fun repondre(offre: String): String {
        poser(local = false, SessionDescription(SessionDescription.Type.OFFER, offre))
        distantePosee()
        val brute = creer { pc.createAnswer(it, MediaConstraints()) }
        val sdp = reglerOpus(brute.description)
        poser(local = true, SessionDescription(SessionDescription.Type.ANSWER, sdp))
        return sdp
    }

    suspend fun poserReponse(reponse: String) {
        if (!offreLocaleEnAttente) return
        offreLocaleEnAttente = false
        poser(local = false, SessionDescription(SessionDescription.Type.ANSWER, reponse))
        distantePosee()
    }

    @Synchronized
    private fun distantePosee() {
        distanteVue = true
        enAttente.forEach { pc.addIceCandidate(it) }
        enAttente.clear()
    }

    /** Un candidat reçu avant la description distante attend qu'elle soit posée. */
    @Synchronized
    fun ajouterCandidat(c: CandidatIce) {
        if (ferme) return
        val candidat = IceCandidate(c.sdpMid, c.sdpMLineIndex, c.candidate)
        if (distanteVue) pc.addIceCandidate(candidat) else enAttente += candidat
    }

    /** Code à six chiffres à comparer à voix haute ; null tant que les deux empreintes ne sont pas connues. */
    fun code(): String? = codeVerification(sdpLocal, sdpDistant)

    /**
     * Octets envoyés et reçus depuis le début de l'appel (transport DTLS, donc
     * un peu plus que la voix seule). Null si libwebrtc ne répond pas.
     */
    suspend fun octets(): Pair<Long, Long>? = suspendCancellableCoroutine { suite ->
        try {
            pc.getStats { rapport ->
                var envoyes = 0L
                var recus = 0L
                for (stat in rapport.statsMap.values) {
                    if (stat.type != "transport") continue
                    envoyes += (stat.members["bytesSent"] as? Number)?.toLong() ?: 0L
                    recus += (stat.members["bytesReceived"] as? Number)?.toLong() ?: 0L
                }
                if (suite.isActive) suite.resume(envoyes to recus)
            }
        } catch (e: Exception) {
            if (suite.isActive) suite.resume(null)
        }
    }

    fun couperMicro(coupe: Boolean) {
        piste?.setEnabled(!coupe)
        CaptureInternet.microCoupe = coupe
    }

    @Synchronized
    fun fermer() {
        if (ferme) return
        ferme = true
        runCatching { pisteDistante?.removeSink(puitsRecu) }
        pisteDistante = null
        runCatching { piste?.setEnabled(false) }
        runCatching { pc.close() }
        runCatching { pc.dispose() }
        runCatching { piste?.dispose() }
        runCatching { source?.dispose() }
    }

    private suspend fun creer(lancer: (SdpObserver) -> Unit): SessionDescription = suspendCancellableCoroutine { suite ->
        lancer(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription) = suite.resume(sdp)
            override fun onCreateFailure(erreur: String?) = suite.resumeWithException(IllegalStateException("Création du SDP impossible"))
            override fun onSetSuccess() {}
            override fun onSetFailure(erreur: String?) {}
        })
    }

    private suspend fun poser(local: Boolean, sdp: SessionDescription) = suspendCancellableCoroutine<Unit> { suite ->
        val obs = object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {}
            override fun onCreateFailure(erreur: String?) {}
            override fun onSetSuccess() = suite.resume(Unit)
            override fun onSetFailure(erreur: String?) = suite.resumeWithException(IllegalStateException("SDP refusé"))
        }
        if (sdp.type != SessionDescription.Type.ROLLBACK) {
            if (local) sdpLocal = sdp.description else sdpDistant = sdp.description
        }
        if (local) pc.setLocalDescription(obs, sdp) else pc.setRemoteDescription(obs, sdp)
    }

    private companion object {
        @Volatile
        private var instance: PeerConnectionFactory? = null

        /** La fabrique est lourde et unique par processus : créée au premier appel, jamais libérée. */
        @Synchronized
        fun obtenirFabrique(contexte: Context): PeerConnectionFactory = instance ?: run {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(contexte).createInitializationOptions())
            // Micro local pour l'enregistrement des appels Internet : le rappel ne coûte rien hors enregistrement.
            val audio = JavaAudioDeviceModule.builder(contexte)
                .setSamplesReadyCallback { s -> CaptureInternet.micro(s.data, s.sampleRate, s.channelCount) }
                .createAudioDeviceModule()
            PeerConnectionFactory.builder().setAudioDeviceModule(audio).createPeerConnectionFactory().also { instance = it }
        }
    }
}
