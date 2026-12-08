package com.finday.app

import com.finday.app.unichat.AdresseInterne
import com.finday.app.unichat.EtatLocalInternet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Épingle et archive locales des conversations Internet seules. */
class EtatLocalInternetTest {

    private val ami = AdresseInterne.compte("ami")
    private val equipe = AdresseInterne.groupe("equipe")

    @Test
    fun epinglerPuisDepinglerParAdresse() {
        val epingle = EtatLocalInternet().epingler(listOf(ami, equipe), true)
        assertTrue(epingle.epingle(ami))
        assertTrue(epingle.epingle(equipe))
        val reste = epingle.epingler(listOf(ami), false)
        assertFalse(reste.epingle(ami))
        assertTrue(reste.epingle(equipe))
    }

    @Test
    fun archiveEtEpingleSontIndependantes() {
        val etat = EtatLocalInternet().epingler(listOf(ami), true).archiver(listOf(ami), true)
        assertTrue(etat.epingle(ami))
        assertTrue(etat.archivee(ami))
        val desarchive = etat.archiver(listOf(ami), false)
        assertTrue(desarchive.epingle(ami))
        assertFalse(desarchive.archivee(ami))
    }

    @Test
    fun epinglerDeuxFoisNeDuplique() {
        val etat = EtatLocalInternet().epingler(listOf(ami), true).epingler(listOf(ami), true)
        assertEquals(setOf(ami), etat.epinglees)
    }

    @Test
    fun uneConversationVideeOublieSesEtats() {
        val etat = EtatLocalInternet().epingler(listOf(ami, equipe), true).archiver(listOf(ami), true)
        val apres = etat.oublier(listOf(ami))
        assertFalse(apres.epingle(ami))
        assertFalse(apres.archivee(ami))
        assertTrue(apres.epingle(equipe))
    }

    @Test
    fun toutesEpinglees() {
        val etat = EtatLocalInternet().epingler(listOf(ami), true)
        assertTrue(etat.toutesEpinglees(listOf(ami)))
        assertFalse(etat.toutesEpinglees(listOf(ami, equipe)))
        // Aucune conversation choisie : le geste n'a pas de sens, jamais « toutes épinglées ».
        assertFalse(etat.toutesEpinglees(emptyList()))
    }

    @Test
    fun l_etat_initial_est_vide() {
        val etat = EtatLocalInternet()
        assertFalse(etat.epingle(ami))
        assertFalse(etat.archivee(ami))
    }
}
