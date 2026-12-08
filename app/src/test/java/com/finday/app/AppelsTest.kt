package com.finday.app

import com.finday.app.appels.CandidatIce
import com.finday.app.appels.DELAI_ABSENCE_MS
import com.finday.app.appels.EtatAppel
import com.finday.app.appels.EvenementAppel
import com.finday.app.appels.MessageAppel
import com.finday.app.appels.PhaseAppel
import com.finday.app.appels.ReponseIce
import com.finday.app.appels.SERVEURS_ICE_REPLI
import com.finday.app.appels.ServeurIce
import com.finday.app.appels.estMessageAppel
import com.finday.app.appels.offreExpiree
import com.finday.app.appels.phaseDeFin
import com.finday.app.appels.reglerOpus
import com.finday.app.appels.serveursUtilisables
import com.finday.app.appels.transition
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Appels voix par Internet : la logique pure, sans téléphone ni WebRTC. */
class AppelsTest {

    // --- Machine à états ---------------------------------------------------------------------

    @Test
    fun appelSortantAboutit() {
        var e = EtatAppel.SORTANT
        e = transition(e, EvenementAppel.SONNERIE_DISTANTE)
        assertEquals(EtatAppel.SONNE, e)
        e = transition(e, EvenementAppel.MEDIA_ETABLI)
        assertEquals(EtatAppel.EN_COURS, e)
        assertEquals(EtatAppel.TERMINE, transition(e, EvenementAppel.RACCROCHER))
    }

    @Test
    fun refusEtOccupeSeulementPourUnAppelSortant() {
        assertEquals(EtatAppel.REFUSE, transition(EtatAppel.SONNE, EvenementAppel.REFUS_DISTANT))
        assertEquals(EtatAppel.OCCUPE, transition(EtatAppel.SORTANT, EvenementAppel.OCCUPE_DISTANT))
        assertEquals(EtatAppel.EN_COURS, transition(EtatAppel.EN_COURS, EvenementAppel.REFUS_DISTANT))
        assertEquals(EtatAppel.ENTRANT, transition(EtatAppel.ENTRANT, EvenementAppel.OCCUPE_DISTANT))
    }

    @Test
    fun appelEntrant() {
        assertEquals(EtatAppel.REFUSE, transition(EtatAppel.ENTRANT, EvenementAppel.REFUSER))
        assertEquals(EtatAppel.EN_COURS, transition(EtatAppel.ENTRANT, EvenementAppel.MEDIA_ETABLI))
        assertEquals(EtatAppel.TERMINE, transition(EtatAppel.ENTRANT, EvenementAppel.FIN_DISTANTE))
        assertEquals(EtatAppel.TERMINE, transition(EtatAppel.ENTRANT, EvenementAppel.DELAI_ABSENCE))
    }

    @Test
    fun delaiEtEchec() {
        assertEquals(EtatAppel.TERMINE, transition(EtatAppel.SONNE, EvenementAppel.DELAI_ABSENCE))
        assertEquals(EtatAppel.ECHEC, transition(EtatAppel.EN_COURS, EvenementAppel.ECHEC))
        assertEquals(EtatAppel.ECHEC, transition(EtatAppel.SORTANT, EvenementAppel.ECHEC))
    }

    @Test
    fun unAppelTermineNeChangePlus() {
        for (fin in listOf(EtatAppel.TERMINE, EtatAppel.REFUSE, EtatAppel.OCCUPE, EtatAppel.ECHEC)) {
            assertTrue(fin.termine)
            for (ev in EvenementAppel.entries) assertEquals(fin, transition(fin, ev))
        }
    }

    @Test
    fun unEvenementSansSensEstIgnore() {
        assertEquals(EtatAppel.EN_COURS, transition(EtatAppel.EN_COURS, EvenementAppel.SONNERIE_DISTANTE))
        assertEquals(EtatAppel.SONNE, transition(EtatAppel.SONNE, EvenementAppel.SONNERIE_DISTANTE))
    }

    @Test
    fun messageDeFinSelonEtat() {
        assertEquals(PhaseAppel.ANNULE, phaseDeFin(EtatAppel.SORTANT))
        assertEquals(PhaseAppel.ANNULE, phaseDeFin(EtatAppel.SONNE))
        assertEquals(PhaseAppel.REFUS, phaseDeFin(EtatAppel.ENTRANT))
        assertEquals(PhaseAppel.FIN, phaseDeFin(EtatAppel.EN_COURS))
        assertNull(phaseDeFin(EtatAppel.TERMINE))
    }

    // --- Sérialisation des messages ----------------------------------------------------------

    @Test
    fun offreFaitLeVoyageAllerRetour() {
        val m = MessageAppel("a1", PhaseAppel.OFFRE, 1000L, sdp = "v=0\r\n")
        assertEquals(m, MessageAppel.depuisJson(m.versJson()))
    }

    @Test
    fun candidatFaitLeVoyageAllerRetour() {
        val m = MessageAppel("a1", PhaseAppel.ICE, 5L, candidat = CandidatIce("0", 0, "candidate:1 1 udp 1 10.0.0.1 9 typ host"))
        assertEquals(m, MessageAppel.depuisJson(m.versJson()))
        val sansMid = m.copy(candidats = listOf(CandidatIce(null, 1, "candidate:2")))
        assertEquals(sansMid, MessageAppel.depuisJson(sansMid.versJson()))
    }

    @Test
    fun phasesSansCorps() {
        for (p in listOf(PhaseAppel.SONNE, PhaseAppel.REFUS, PhaseAppel.OCCUPE, PhaseAppel.FIN, PhaseAppel.ANNULE)) {
            val m = MessageAppel("a1", p, 9L)
            assertEquals(m, MessageAppel.depuisJson(m.versJson()))
        }
    }

    @Test
    fun contratDuMessage() {
        val j = MessageAppel("a1", PhaseAppel.SONNE, 9L).versJson()
        assertEquals("appel", (j["t"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertEquals("sonne", (j["phase"] as kotlinx.serialization.json.JsonPrimitive).content)
    }

    @Test
    fun messageInvalideEstRefuse() {
        assertNull(MessageAppel.depuisJson(buildJsonObject { put("t", "appel"); put("appel", "a"); put("phase", "inconnue") }))
        assertNull(MessageAppel.depuisJson(buildJsonObject { put("t", "appel"); put("phase", "fin") }))
        // Offre ou réponse sans SDP, candidat sans candidat.
        assertNull(MessageAppel.depuisJson(buildJsonObject { put("t", "appel"); put("appel", "a"); put("phase", "offre") }))
        assertNull(MessageAppel.depuisJson(buildJsonObject { put("t", "appel"); put("appel", "a"); put("phase", "ice") }))
        // Pas une signalisation d'appel du tout.
        assertNull(MessageAppel.depuisJson(buildJsonObject { put("appel", "a"); put("phase", "fin") }))
    }

    // --- Filtrage : la signalisation n'est jamais un message ---------------------------------

    @Test
    fun laSignalisationEstReconnue() {
        assertTrue(estMessageAppel(MessageAppel("a", PhaseAppel.FIN, 1L).versJson()))
        // Entrée de la messagerie après ouverture de l'enveloppe : son type est celui de l'action.
        assertTrue(estMessageAppel(buildJsonObject { put("type", "appel") }))
    }

    @Test
    fun unMessageOrdinaireNEstPasUnAppel() {
        val texte: JsonObject = buildJsonObject { put("type", "message"); put("texte", "appel") }
        assertFalse(estMessageAppel(texte))
        assertFalse(estMessageAppel(buildJsonObject { put("action", "reaction") }))
        assertFalse(estMessageAppel(JsonObject(emptyMap())))
    }

    @Test
    fun offreTropAncienneEstIgnoree() {
        assertFalse(offreExpiree(1_000L, 1_000L + DELAI_ABSENCE_MS))
        assertTrue(offreExpiree(1_000L, 1_001L + DELAI_ABSENCE_MS))
    }

    // --- Serveurs ICE et réglages audio ------------------------------------------------------

    @Test
    fun repliSiLaRouteNeDonneRien() {
        assertEquals(SERVEURS_ICE_REPLI, serveursUtilisables(null))
        assertEquals(SERVEURS_ICE_REPLI, serveursUtilisables(ReponseIce(emptyList())))
        assertEquals("stun:stun.cloudflare.com:3478", SERVEURS_ICE_REPLI.single().urls.single())
    }

    @Test
    fun serveursVidesEcartes() {
        val bon = ServeurIce(listOf("turn:turn.exemple:3478"), "u", "p")
        val r = serveursUtilisables(ReponseIce(listOf(ServeurIce(emptyList()), ServeurIce(listOf(" ")), bon)))
        assertEquals(listOf(bon), r)
    }

    @Test
    fun opusRecoitSesReglages() {
        val sdp = "m=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=rtpmap:111 opus/48000/2\r\na=fmtp:111 minptime=10;useinbandfec=0\r\n"
        val r = reglerOpus(sdp)
        assertTrue(r.contains("a=fmtp:111 minptime=10;useinbandfec=0;usedtx=1;maxaveragebitrate=24000;stereo=0"))
        assertTrue(r.contains("\r\n"))
        // Un réglage déjà présent n'est pas écrasé.
        assertFalse(r.contains("useinbandfec=1"))
    }

    @Test
    fun sdpSansOpusInchange() {
        val sdp = "m=audio 9 RTP/AVP 0\na=rtpmap:0 PCMU/8000\n"
        assertEquals(sdp, reglerOpus(sdp))
        assertNotNull(reglerOpus(""))
    }
}
