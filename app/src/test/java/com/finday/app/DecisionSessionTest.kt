package com.finday.app

import com.finday.app.unichat.donnees.DecisionSession
import com.finday.app.unichat.donnees.ErreurServeur
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

/** Quand la session est-elle oubliée : seulement si le serveur le confirme sans ambiguïté. */
class DecisionSessionTest {

    private fun refus(statut: Int, code: String) = ErreurServeur(statut, code, "refus")

    @Test
    fun sessionCompromiseOublieSansSecondAppel() = runBlocking {
        var appels = 0
        val motif = DecisionSession.motifOubli(refus(401, "session_compromise")) { appels++; null }
        assertEquals(DecisionSession.MOTIF_COMPROMISE, motif)
        assertEquals(0, appels)
    }

    @Test
    fun unPremier401IsoleNeSuffitPas() = runBlocking {
        // Le second appel réussit : le premier 401 était accidentel.
        assertNull(DecisionSession.motifOubli(refus(401, "non_connecte")) { null })
    }

    @Test
    fun deuxiemeRefus401ConfirmeLOubli() = runBlocking {
        val motif = DecisionSession.motifOubli(refus(401, "non_connecte")) { refus(401, "non_connecte") }
        assertEquals(DecisionSession.MOTIF_CONFIRME, motif)
    }

    @Test
    fun uneCoupureReseauAuSecondAppelNeConfirmePas() = runBlocking {
        assertNull(DecisionSession.motifOubli(refus(401, "non_connecte")) { IOException("hors ligne") })
    }

    @Test
    fun unSecondRefusAutreQue401NeConfirmePas() = runBlocking {
        assertNull(DecisionSession.motifOubli(refus(401, "non_connecte")) { refus(500, "erreur") })
    }

    @Test
    fun lesAutresStatutsNeFermentJamais() = runBlocking {
        var appels = 0
        for (statut in listOf(400, 403, 404, 429, 500, 503)) {
            assertNull(DecisionSession.motifOubli(refus(statut, "x")) { appels++; refus(401, "non_connecte") })
        }
        assertFalse(appels > 0)
    }
}
