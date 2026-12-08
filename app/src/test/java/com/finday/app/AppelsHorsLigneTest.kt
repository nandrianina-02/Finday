package com.finday.app

import android.app.NotificationManager
import android.media.AudioManager
import com.finday.app.appels.CANDIDATS_PAR_MESSAGE
import com.finday.app.appels.CandidatIce
import com.finday.app.appels.DELAI_ABSENCE_MS
import com.finday.app.appels.INTERVALLE_ICE_MS
import com.finday.app.appels.MessageAppel
import com.finday.app.appels.ModeSonnerie
import com.finday.app.appels.PhaseAppel
import com.finday.app.appels.delaiAvantEnvoiIce
import com.finday.app.appels.doitSonner
import com.finday.app.appels.modeSonnerie
import com.finday.app.appels.regrouperCandidats
import com.finday.app.appels.sonnerieRestanteMs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Appels Internet, lot 2 (sonnerie application fermée) : la logique pure, sans téléphone. */
class AppelsHorsLigneTest {

    private fun candidat(n: Int) = CandidatIce("0", 0, "candidate:$n 1 udp 1 10.0.0.$n 9 typ host")

    // --- Regroupement des candidats ----------------------------------------------------------

    @Test
    fun premierEnvoiPartSansAttente() {
        assertEquals(0L, delaiAvantEnvoiIce(null, 10_000L))
    }

    @Test
    fun deuxEnvoisSontEspacesDeTrenteCentsMillisecondes() {
        assertEquals(INTERVALLE_ICE_MS, 300L)
        // 100 ms après le dernier envoi : il reste 200 ms.
        assertEquals(200L, delaiAvantEnvoiIce(10_000L, 10_100L))
        assertEquals(300L, delaiAvantEnvoiIce(10_000L, 10_000L))
        assertEquals(0L, delaiAvantEnvoiIce(10_000L, 10_300L))
        // Horloge qui recule : jamais plus que l'intervalle.
        assertEquals(300L, delaiAvantEnvoiIce(10_000L, 9_000L))
    }

    @Test
    fun regroupementGardeLOrdreEtBorneLaTaille() {
        val tous = (1..(CANDIDATS_PAR_MESSAGE * 2 + 3)).map(::candidat)
        val lots = regrouperCandidats(tous)
        assertEquals(3, lots.size)
        assertEquals(CANDIDATS_PAR_MESSAGE, lots[0].size)
        assertEquals(3, lots[2].size)
        assertEquals(tous, lots.flatten())
        assertTrue(regrouperCandidats(emptyList()).isEmpty())
        assertEquals(listOf(listOf(candidat(1)), listOf(candidat(2))), regrouperCandidats(listOf(candidat(1), candidat(2)), max = 0))
    }

    @Test
    fun messageIceAPlusieursCandidatsFaitLeVoyageAllerRetour() {
        val m = MessageAppel("a1", PhaseAppel.ICE, 5L, candidats = listOf(candidat(1), CandidatIce(null, 1, "candidate:2"), candidat(3)))
        assertEquals(m, MessageAppel.depuisJson(m.versJson()))
        val j = m.versJson()
        assertEquals(3, (j["candidats"] as JsonArray).size)
        // Plusieurs candidats : pas d'ancien champ « candidat ».
        assertNull(j["candidat"])
    }

    @Test
    fun unSeulCandidatResteLisibleParLesAnciensClients() {
        val m = MessageAppel("a1", PhaseAppel.ICE, 5L, candidat = candidat(1))
        val j = m.versJson()
        assertEquals(1, (j["candidats"] as JsonArray).size)
        assertEquals(candidat(1).candidate, ((j["candidat"] as JsonObject)["candidate"] as JsonPrimitive).content)
    }

    @Test
    fun ancienMessageIceACandidatUniqueEstLu() {
        // Forme du lot 1 : aucun tableau « candidats », seulement « candidat ».
        val ancien = buildJsonObject {
            put("t", "appel")
            put("appel", "a1")
            put("phase", "ice")
            put("date", 5L)
            put(
                "candidat",
                buildJsonObject {
                    put("sdpMid", "0")
                    put("sdpMLineIndex", 0)
                    put("candidate", "candidate:7 1 udp 1 10.0.0.7 9 typ host")
                },
            )
        }
        val lu = MessageAppel.depuisJson(ancien)!!
        assertEquals(listOf(CandidatIce("0", 0, "candidate:7 1 udp 1 10.0.0.7 9 typ host")), lu.candidats)
        assertEquals(lu.candidats.first(), lu.candidat)
    }

    @Test
    fun entreeInvalideEstEcarteeSansPerdreLesAutres() {
        val j = buildJsonObject {
            put("t", "appel")
            put("appel", "a1")
            put("phase", "ice")
            put(
                "candidats",
                JsonArray(
                    listOf(
                        buildJsonObject { put("candidate", "") },
                        buildJsonObject { put("sdpMid", "0"); put("sdpMLineIndex", 1); put("candidate", "candidate:9") },
                    ),
                ),
            )
        }
        assertEquals(listOf(CandidatIce("0", 1, "candidate:9")), MessageAppel.depuisJson(j)!!.candidats)
        // Tableau vide et pas d'ancien champ : le message ice ne mène à rien.
        assertNull(MessageAppel.depuisJson(buildJsonObject { put("t", "appel"); put("appel", "a1"); put("phase", "ice"); put("candidats", JsonArray(emptyList())) }))
    }

    // --- Décision de sonner selon l'âge de l'offre -------------------------------------------

    @Test
    fun offreRecenteSonne() {
        assertTrue(doitSonner(envoyeeLe = 100_000L, maintenant = 100_500L, dejaTraitee = false))
        assertTrue(doitSonner(100_000L, 100_000L + DELAI_ABSENCE_MS, false))
    }

    @Test
    fun offreDePlusDeQuaranteCinqSecondesNeSonnePas() {
        assertFalse(doitSonner(100_000L, 100_000L + DELAI_ABSENCE_MS + 1, false))
        assertFalse(doitSonner(100_000L, 400_000L, false))
    }

    @Test
    fun offreDejaTraiteeNeSonnePasDeuxFois() {
        assertFalse(doitSonner(100_000L, 100_100L, dejaTraitee = true))
    }

    @Test
    fun sonnerieSArreteQuaranteCinqSecondesApresLEnvoiPasLaReception() {
        // Offre reçue 10 s après l'envoi (réveil lent) : il reste 35 s.
        assertEquals(35_000L, sonnerieRestanteMs(100_000L, 110_000L))
        assertEquals(DELAI_ABSENCE_MS, sonnerieRestanteMs(100_000L, 100_000L))
        // Presque expirée : un minimum pour ne pas clignoter.
        assertEquals(1_000L, sonnerieRestanteMs(100_000L, 100_000L + DELAI_ABSENCE_MS - 10))
    }

    // --- Mode du téléphone -------------------------------------------------------------------

    @Test
    fun sonnerieRespecteLeModeDuTelephone() {
        val tout = NotificationManager.INTERRUPTION_FILTER_ALL
        assertEquals(ModeSonnerie.SONNER, modeSonnerie(AudioManager.RINGER_MODE_NORMAL, tout))
        assertEquals(ModeSonnerie.VIBRER, modeSonnerie(AudioManager.RINGER_MODE_VIBRATE, tout))
        assertEquals(ModeSonnerie.SILENCE, modeSonnerie(AudioManager.RINGER_MODE_SILENT, tout))
        // Ne pas déranger l'emporte sur le mode sonnerie.
        assertEquals(ModeSonnerie.SILENCE, modeSonnerie(AudioManager.RINGER_MODE_NORMAL, NotificationManager.INTERRUPTION_FILTER_NONE))
        assertEquals(ModeSonnerie.SILENCE, modeSonnerie(AudioManager.RINGER_MODE_NORMAL, NotificationManager.INTERRUPTION_FILTER_PRIORITY))
    }
}
