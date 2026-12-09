package com.finday.app

import com.finday.app.core.sons.DernierMessage
import com.finday.app.core.sons.LogiqueSons
import com.finday.app.core.sons.ModeSonnerie
import com.finday.app.core.sons.Son
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sons des discussions : quand un son peut sonner, et quand une liste de messages en annonce un. */
class LogiqueSonsTest {

    @Test
    fun sonSeulementEnModeNormalSansGeneNiAppel() {
        assertTrue(LogiqueSons.peutJouer(true, ModeSonnerie.NORMAL, nePasDeranger = false, enAppel = false))
        assertFalse(LogiqueSons.peutJouer(false, ModeSonnerie.NORMAL, nePasDeranger = false, enAppel = false))
        assertFalse(LogiqueSons.peutJouer(true, ModeSonnerie.VIBREUR, nePasDeranger = false, enAppel = false))
        assertFalse(LogiqueSons.peutJouer(true, ModeSonnerie.SILENCIEUX, nePasDeranger = false, enAppel = false))
        assertFalse(LogiqueSons.peutJouer(true, ModeSonnerie.NORMAL, nePasDeranger = true, enAppel = false))
        assertFalse(LogiqueSons.peutJouer(true, ModeSonnerie.NORMAL, nePasDeranger = false, enAppel = true))
    }

    private val avant = DernierMessage("s1", 1_000L, recu = true)
    private val apresLeChargement = LogiqueSons.DELAI_CHARGEMENT_MS + 1

    @Test
    fun messageRecuDansLaDiscussionVisibleFaitSonner() {
        val nouveau = DernierMessage("s2", 2_000L, recu = true)
        assertEquals(Son.RECEPTION, LogiqueSons.sonDeReception(avant, nouveau, visible = true, ecouleMs = apresLeChargement))
    }

    @Test
    fun ouvertureEtChargementNeSonnentJamais() {
        val nouveau = DernierMessage("s2", 2_000L, recu = true)
        assertNull(LogiqueSons.sonDeReception(null, nouveau, visible = true, ecouleMs = apresLeChargement))
        assertNull(LogiqueSons.sonDeReception(avant, nouveau, visible = true, ecouleMs = 100L))
    }

    @Test
    fun discussionPasVisibleOuMessageEcritIciNeSonnentPas() {
        val recu = DernierMessage("s2", 2_000L, recu = true)
        assertNull(LogiqueSons.sonDeReception(avant, recu, visible = false, ecouleMs = apresLeChargement))
        val ecrit = DernierMessage("s3", 3_000L, recu = false)
        assertNull(LogiqueSons.sonDeReception(avant, ecrit, visible = true, ecouleMs = apresLeChargement))
    }

    @Test
    fun suppressionOuListeInchangeeNeSonnentPas() {
        // Le message le plus récent disparaît : le suivant, plus ancien, n'est pas une arrivée.
        val plusAncien = DernierMessage("s0", 500L, recu = true)
        assertNull(LogiqueSons.sonDeReception(avant, plusAncien, visible = true, ecouleMs = apresLeChargement))
        assertNull(LogiqueSons.sonDeReception(avant, avant, visible = true, ecouleMs = apresLeChargement))
        assertNull(LogiqueSons.sonDeReception(avant, null, visible = true, ecouleMs = apresLeChargement))
    }
}
