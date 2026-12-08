package com.finday.app.appels

import com.finday.app.unichat.donnees.entier
import com.finday.app.unichat.donnees.objet
import com.finday.app.unichat.donnees.texte
import com.finday.app.unichat.donnees.texteOuNul
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Phases de la signalisation d'un appel (FINDAY.md, section 12). */
enum class PhaseAppel(val code: String) {
    OFFRE("offre"),
    REPONSE("reponse"),
    ICE("ice"),
    SONNE("sonne"),
    REFUS("refus"),
    OCCUPE("occupe"),
    FIN("fin"),
    ANNULE("annule");

    companion object {
        fun depuis(code: String): PhaseAppel? = entries.find { it.code == code }
    }
}

/** Un candidat ICE, dans la forme que libwebrtc attend pour le reconstruire. */
data class CandidatIce(val sdpMid: String?, val sdpMLineIndex: Int, val candidate: String)

/**
 * Un message de signalisation. Il voyage dans une enveloppe chiffrée de bout
 * en bout comme une action de la messagerie : le serveur ne peut ni lire ni
 * modifier le SDP, donc ni substituer l'empreinte DTLS (étude, section 5).
 */
data class MessageAppel(
    val appel: String,
    val phase: PhaseAppel,
    val date: Long,
    val sdp: String? = null,
    val candidat: CandidatIce? = null,
) {
    /**
     * `action` est ce que le déchiffreur de la messagerie exige d'un contenu
     * qui n'est pas un message ; `t` est le nom du contrat serveur.
     */
    fun versJson(): JsonObject = buildJsonObject {
        put("v", 1)
        put("action", ACTION)
        put("t", ACTION)
        put("appel", appel)
        put("phase", phase.code)
        put("date", date)
        sdp?.let { put("sdp", it) }
        candidat?.let {
            put("candidat", buildJsonObject {
                if (it.sdpMid != null) put("sdpMid", it.sdpMid) else put("sdpMid", JsonPrimitive(null as String?))
                put("sdpMLineIndex", it.sdpMLineIndex)
                put("candidate", it.candidate)
            })
        }
    }

    companion object {
        const val ACTION = "appel"

        /** Null si le contenu n'est pas un message d'appel valide : il est alors ignoré. */
        fun depuisJson(o: JsonObject): MessageAppel? {
            if (!estMessageAppel(o)) return null
            val id = o.texte("appel").takeIf { it.isNotBlank() } ?: return null
            val phase = PhaseAppel.depuis(o.texte("phase")) ?: return null
            val sdp = o.texteOuNul("sdp")
            val candidat = o.objet("candidat")?.let { c ->
                val ligne = c.texte("candidate").takeIf { it.isNotBlank() } ?: return null
                CandidatIce(c.texteOuNul("sdpMid"), (c.entier("sdpMLineIndex") ?: 0L).toInt(), ligne)
            }
            // Une offre ou une réponse sans SDP, ou un candidat sans candidat, ne mène à rien.
            if ((phase == PhaseAppel.OFFRE || phase == PhaseAppel.REPONSE) && sdp.isNullOrBlank()) return null
            if (phase == PhaseAppel.ICE && candidat == null) return null
            return MessageAppel(id, phase, o.entier("date") ?: 0L, sdp, candidat)
        }
    }
}

/** Vrai pour une charge de signalisation d'appel : elle ne doit jamais être rangée comme un message. */
fun estMessageAppel(o: JsonObject): Boolean =
    o.texteOuNul("t") == MessageAppel.ACTION || o.texteOuNul("action") == MessageAppel.ACTION || o.texteOuNul("type") == MessageAppel.ACTION

/** Durée de vie d'une offre : au-delà, l'appel est manqué et l'offre ignorée (FINDAY.md, section 12). */
const val DELAI_ABSENCE_MS = 45_000L

/** Une offre plus vieille que le délai d'absence n'est pas présentée (appel manqué). */
fun offreExpiree(envoyeeLe: Long, maintenant: Long): Boolean = maintenant - envoyeeLe > DELAI_ABSENCE_MS
