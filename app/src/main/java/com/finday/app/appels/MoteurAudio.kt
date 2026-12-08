package com.finday.app.appels

import android.content.Context
import kotlinx.coroutines.suspendCancellableCoroutine
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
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
    fun connexionPerdue()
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
    private val enAttente = mutableListOf<IceCandidate>()
    @Volatile
    private var ferme = false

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
        pc.addTrack(p, listOf("finday"))
    }

    private fun observateur() = object : PeerConnection.Observer {
        override fun onSignalingChange(etat: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(etat: PeerConnection.IceConnectionState?) {
            if (ferme) return
            when (etat) {
                PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> ecouteur.mediaEtabli()
                PeerConnection.IceConnectionState.FAILED -> ecouteur.connexionPerdue()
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
        override fun onAddTrack(r: RtpReceiver?, flux: Array<out MediaStream>?) {}
    }

    /** Offre locale, prête à être envoyée ; le SDP est ajusté pour Opus avant d'être posé. */
    suspend fun creerOffre(): String {
        val contraintes = MediaConstraints().apply { mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true")) }
        val brute = creer { pc.createOffer(it, contraintes) }
        val sdp = reglerOpus(brute.description)
        poser(local = true, SessionDescription(SessionDescription.Type.OFFER, sdp))
        return sdp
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

    fun couperMicro(coupe: Boolean) {
        piste?.setEnabled(!coupe)
    }

    @Synchronized
    fun fermer() {
        if (ferme) return
        ferme = true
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
        if (local) pc.setLocalDescription(obs, sdp) else pc.setRemoteDescription(obs, sdp)
    }

    private companion object {
        @Volatile
        private var instance: PeerConnectionFactory? = null

        /** La fabrique est lourde et unique par processus : créée au premier appel, jamais libérée. */
        @Synchronized
        fun obtenirFabrique(contexte: Context): PeerConnectionFactory = instance ?: run {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(contexte).createInitializationOptions())
            val audio = JavaAudioDeviceModule.builder(contexte).createAudioDeviceModule()
            PeerConnectionFactory.builder().setAudioDeviceModule(audio).createPeerConnectionFactory().also { instance = it }
        }
    }
}
