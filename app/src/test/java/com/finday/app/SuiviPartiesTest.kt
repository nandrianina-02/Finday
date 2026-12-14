package com.finday.app

import com.finday.app.sms.SuiviParties
import com.finday.app.sms.SuiviParties.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** SMS en plusieurs parties : « envoyé » seulement si toutes les parties l'ont été (CDC 7, 9). */
class SuiviPartiesTest {

    /** Rejoue une suite de retours (partie, réussie) en passant par l'encodage, comme le récepteur. */
    private fun rejouer(total: Int, retours: List<Pair<Int, Boolean>>, essai: Long = 100L): List<Decision> {
        var texte: String? = null
        return retours.map { (partie, ok) ->
            val r = SuiviParties.appliquer(SuiviParties.decoder(texte), essai, partie, total, ok)
            texte = r.etat?.encoder()
            r.decision
        }
    }

    @Test
    fun simplePartieReussie() {
        assertEquals(listOf(Decision.MARQUER_ENVOYE), rejouer(1, listOf(0 to true)))
    }

    @Test
    fun toutesLesPartiesReussies() {
        assertEquals(
            listOf(Decision.RIEN, Decision.RIEN, Decision.MARQUER_ENVOYE),
            rejouer(3, listOf(0 to true, 1 to true, 2 to true)),
        )
    }

    @Test
    fun echecPuisDernierePartieReussie() {
        assertEquals(
            listOf(Decision.MARQUER_ECHOUE, Decision.RIEN, Decision.RIEN),
            rejouer(3, listOf(0 to false, 1 to true, 2 to true)),
        )
    }

    @Test
    fun ordreQuelconque() {
        // La dernière partie arrive la première : rien n'est conclu avant les autres.
        assertEquals(
            listOf(Decision.RIEN, Decision.RIEN, Decision.MARQUER_ENVOYE),
            rejouer(3, listOf(2 to true, 0 to true, 1 to true)),
        )
    }

    @Test
    fun unSeulAvisDEchec() {
        assertEquals(
            listOf(Decision.MARQUER_ECHOUE, Decision.RIEN),
            rejouer(2, listOf(0 to false, 1 to false)),
        )
    }

    @Test
    fun nouvelEssaiRepartDeZero() {
        val echec = SuiviParties.appliquer(null, 100L, 0, 2, false)
        val essai2a = SuiviParties.appliquer(echec.etat, 200L, 0, 2, true)
        assertEquals(Decision.RIEN, essai2a.decision)
        // Retour tardif de l'essai précédent : ignoré.
        val tardif = SuiviParties.appliquer(essai2a.etat, 100L, 1, 2, false)
        assertEquals(Decision.RIEN, tardif.decision)
        val essai2b = SuiviParties.appliquer(tardif.etat, 200L, 1, 2, true)
        assertEquals(Decision.MARQUER_ENVOYE, essai2b.decision)
        assertNull(essai2b.etat)
    }

    @Test
    fun encodageAllerRetour() {
        val e = SuiviParties.Etat(123L, 4, true, setOf(0, 2))
        assertEquals(e, SuiviParties.decoder(e.encoder()))
        assertEquals(SuiviParties.Etat(5L, 2, false, emptySet()), SuiviParties.decoder(SuiviParties.Etat(5L, 2, false, emptySet()).encoder()))
        assertNull(SuiviParties.decoder("abime"))
    }
}
