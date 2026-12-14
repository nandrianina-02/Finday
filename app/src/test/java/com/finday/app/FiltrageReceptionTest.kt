package com.finday.app

import com.finday.app.sms.FiltrageReception
import com.finday.app.sms.FiltrageReception.Traitement
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Filtres d'un SMS reçu (CDC 6), communs à la réception normale et à celle d'avant le déverrouillage. */
class FiltrageReceptionTest {

    private fun decider(
        bloque: Boolean = false,
        inconnuEnSpam: Boolean = false,
        repertoireLisible: Boolean = true,
        inconnu: Boolean = false,
        filtreMots: Boolean = false,
        mots: Boolean = false,
        repertoireConsulte: (() -> Unit)? = null,
    ): Traitement = runBlocking {
        FiltrageReception.decider(
            bloque = { bloque },
            inconnuEnSpam = inconnuEnSpam,
            repertoireLisible = repertoireLisible,
            estInconnu = { repertoireConsulte?.invoke(); inconnu },
            filtreMots = filtreMots,
            correspondMots = { mots },
        )
    }

    @Test
    fun bloqueVaEnSpamAvantTout() {
        assertEquals(Traitement.SPAM, decider(bloque = true, filtreMots = true, mots = true))
    }

    @Test
    fun inconnuEnSpamSeulementSiDemandeEtRepertoireLisible() {
        assertEquals(Traitement.SPAM, decider(inconnuEnSpam = true, inconnu = true))
        assertEquals(Traitement.NOTIFIER, decider(inconnuEnSpam = false, inconnu = true))
        // Répertoire illisible : tout le monde serait inconnu, rien ne part en spam.
        assertEquals(Traitement.NOTIFIER, decider(inconnuEnSpam = true, repertoireLisible = false, inconnu = true))
        assertEquals(Traitement.NOTIFIER, decider(inconnuEnSpam = true, inconnu = false))
    }

    @Test
    fun motsDuFiltreSansNotificationPourUnInconnu() {
        assertEquals(Traitement.SILENCE, decider(filtreMots = true, inconnu = true, mots = true))
        assertEquals(Traitement.NOTIFIER, decider(filtreMots = true, inconnu = false, mots = true))
        assertEquals(Traitement.NOTIFIER, decider(filtreMots = false, inconnu = true, mots = true))
        assertEquals(Traitement.NOTIFIER, decider(filtreMots = true, inconnu = true, mots = false))
    }

    @Test
    fun repertoireConsulteSeulementSiUneRegleLeDemande() {
        var consulte = false
        assertEquals(Traitement.NOTIFIER, decider(repertoireConsulte = { consulte = true }))
        assertFalse(consulte)
    }
}
