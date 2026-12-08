package com.finday.app.appels

import com.finday.app.unichat.donnees.entier
import com.finday.app.unichat.donnees.objet
import com.finday.app.unichat.donnees.texte
import com.finday.app.unichat.donnees.texteOuNul
import com.finday.app.unichat.donnees.vrai
import kotlinx.serialization.json.JsonArray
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
    ANNULE("annule"),
    /** Un autre appareil du même compte a répondu ou refusé : celui-ci cesse de sonner (lot 3). */
    PRIS("pris"),
    /** Le correspondant a mis l'appel en attente (appel téléphonique entrant, lot 3). */
    ATTENTE("attente"),
    REPRISE("reprise");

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
    /** Un message `ice` porte une liste : les candidats sont regroupés avant l'envoi (lot 2). */
    val candidats: List<CandidatIce> = emptyList(),
    /**
     * Offre de renégociation (redémarrage ICE) d'un appel déjà établi, de même
     * identifiant : le correspondant la traite comme une reconnexion, jamais
     * comme un nouvel appel qui sonne. Un lecteur du lot 1 ou 2 la prend pour
     * une offre déjà vue et l'ignore, sans sonner.
     */
    val relance: Boolean = false,
) {
    /** Compatibilité du lot 1, où un message `ice` ne portait qu'un seul candidat. */
    constructor(appel: String, phase: PhaseAppel, date: Long, sdp: String? = null, candidat: CandidatIce?) :
        this(appel, phase, date, sdp, listOfNotNull(candidat))

    val candidat: CandidatIce? get() = candidats.firstOrNull()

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
        if (relance) put("relance", true)
        if (candidats.isNotEmpty()) {
            put("candidats", JsonArray(candidats.map { it.versJson() }))
            // Un lecteur du lot 1 ne connaît que « candidat » : un seul candidat reste lisible par lui.
            if (candidats.size == 1) put("candidat", candidats.first().versJson())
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
            val candidats = lireCandidats(o)
            // Une offre ou une réponse sans SDP, ou un message ice sans candidat, ne mène à rien.
            if ((phase == PhaseAppel.OFFRE || phase == PhaseAppel.REPONSE) && sdp.isNullOrBlank()) return null
            if (phase == PhaseAppel.ICE && candidats.isEmpty()) return null
            return MessageAppel(id, phase, o.entier("date") ?: 0L, sdp, candidats, relance = phase == PhaseAppel.OFFRE && o.vrai("relance"))
        }

        /**
         * Les candidats d'un message `ice` : la liste `candidats`, ou l'ancien
         * champ `candidat` à un seul élément. Une entrée invalide est écartée
         * sans invalider les autres.
         */
        fun lireCandidats(o: JsonObject): List<CandidatIce> {
            val liste = (o["candidats"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(::lireCandidat) }.orEmpty()
            if (liste.isNotEmpty()) return liste
            return listOfNotNull(o.objet("candidat")?.let(::lireCandidat))
        }

        private fun lireCandidat(c: JsonObject): CandidatIce? {
            val ligne = c.texte("candidate").takeIf { it.isNotBlank() } ?: return null
            return CandidatIce(c.texteOuNul("sdpMid"), (c.entier("sdpMLineIndex") ?: 0L).toInt(), ligne)
        }
    }
}

private fun CandidatIce.versJson(): JsonObject = buildJsonObject {
    if (sdpMid != null) put("sdpMid", sdpMid) else put("sdpMid", JsonPrimitive(null as String?))
    put("sdpMLineIndex", sdpMLineIndex)
    put("candidate", candidate)
}

/** Nombre maximal de candidats par message `ice` : un message reste petit, donc chiffrable et envoyable sans rafale. */
const val CANDIDATS_PAR_MESSAGE = 12

/** Intervalle minimal entre deux messages `ice` : le serveur limite le débit d'envoi (FINDAY.md, section 12, lot 2). */
const val INTERVALLE_ICE_MS = 300L

/**
 * Délai à attendre avant d'envoyer le prochain lot de candidats : au plus un
 * message toutes les [intervalle] ms. Zéro si le dernier envoi est assez ancien
 * (ou s'il n'y en a pas eu), pour ne pas retarder le premier candidat.
 */
fun delaiAvantEnvoiIce(dernierEnvoiLe: Long?, maintenant: Long, intervalle: Long = INTERVALLE_ICE_MS): Long {
    if (dernierEnvoiLe == null) return 0L
    return (dernierEnvoiLe + intervalle - maintenant).coerceIn(0L, intervalle)
}

/** Découpe les candidats en messages d'au plus [max] éléments, dans l'ordre. */
fun regrouperCandidats(candidats: List<CandidatIce>, max: Int = CANDIDATS_PAR_MESSAGE): List<List<CandidatIce>> =
    candidats.chunked(max.coerceAtLeast(1))

/** Vrai pour une charge de signalisation d'appel : elle ne doit jamais être rangée comme un message. */
fun estMessageAppel(o: JsonObject): Boolean =
    o.texteOuNul("t") == MessageAppel.ACTION || o.texteOuNul("action") == MessageAppel.ACTION || o.texteOuNul("type") == MessageAppel.ACTION

/** Durée de vie d'une offre : au-delà, l'appel est manqué et l'offre ignorée (FINDAY.md, section 12). */
const val DELAI_ABSENCE_MS = 45_000L

/** Laisse partir le dernier message d'appel (fin, refus) avant de fermer la connexion temps réel. */
const val DELAI_LIBERATION_MS = 5_000L

/** Valeur du champ clair `urgence` de l'enveloppe d'une offre : le serveur réveille alors les appareils du destinataire. */
const val URGENCE_APPEL = "appel"

/** Une offre plus vieille que le délai d'absence n'est pas présentée (appel manqué). */
fun offreExpiree(envoyeeLe: Long, maintenant: Long): Boolean = maintenant - envoyeeLe > DELAI_ABSENCE_MS

/** Sonnerie minimale accordée à une offre qui arrive tout juste dans le délai : en dessous, la notification clignoterait. */
private const val SONNERIE_MIN_MS = 1_000L

/**
 * Faut-il sonner pour cette offre ? Oui tant qu'elle a moins de 45 s, que ce
 * soit Finday ouvert ou fermé (réveil par Firebase) ; une offre déjà traitée
 * (rejouée par une resynchronisation) ne sonne jamais deux fois.
 */
fun doitSonner(envoyeeLe: Long, maintenant: Long, dejaTraitee: Boolean): Boolean =
    !dejaTraitee && !offreExpiree(envoyeeLe, maintenant)

/** Durée de sonnerie restante pour une offre envoyée à [envoyeeLe] : le délai de 45 s court depuis l'envoi, pas depuis la réception. */
fun sonnerieRestanteMs(envoyeeLe: Long, maintenant: Long): Long =
    (DELAI_ABSENCE_MS - (maintenant - envoyeeLe)).coerceAtLeast(SONNERIE_MIN_MS)
