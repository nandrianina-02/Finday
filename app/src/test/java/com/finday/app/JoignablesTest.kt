package com.finday.app

import com.finday.app.unichat.ContactInternet
import com.finday.app.unichat.derniersContacts
import com.finday.app.unichat.nouveauxArrivants
import com.finday.app.unichat.suggestionsJoignables
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JoignablesTest {
    private fun contact(id: String, nom: String, numero: String) = ContactInternet(id, nom, null, numero)

    private val alice = contact("a", "Alice", "+261341111111")
    private val bob = contact("b", "bob", "+261342222222")
    private val chloe = contact("c", "Chloé", "+261333333333")

    @Test
    fun suggestionsLesPlusRecentsDAbord() {
        val dates = mapOf("a" to 100L, "b" to 300L, "c" to 200L)
        val noms = suggestionsJoignables(listOf(alice, bob, chloe), dates, 10).map { it.nom }
        assertEquals(listOf("bob", "Chloé", "Alice"), noms)
    }

    @Test
    fun suggestionsSansHistoriqueParNomSansTenirCompteDeLaCasse() {
        val noms = suggestionsJoignables(listOf(chloe, bob, alice), emptyMap(), 10).map { it.nom }
        assertEquals(listOf("Alice", "bob", "Chloé"), noms)
    }

    @Test
    fun suggestionsContactesAvantJamaisContactes() {
        val noms = suggestionsJoignables(listOf(alice, bob, chloe), mapOf("c" to 5L), 10).map { it.nom }
        assertEquals("Chloé", noms.first())
    }

    @Test
    fun suggestionsUnCompteAPlusieursNumerosNApparaitQuUneFois() {
        val autre = contact("a", "Alice", "+261349999999")
        val liste = suggestionsJoignables(listOf(autre, alice), emptyMap(), 10)
        assertEquals(1, liste.size)
        // Le numéro retenu ne dépend pas de l'ordre d'arrivée.
        assertEquals(alice.numero, liste.first().numero)
    }

    @Test
    fun suggestionsLimiteEtListeVide() {
        assertEquals(2, suggestionsJoignables(listOf(alice, bob, chloe), emptyMap(), 2).size)
        assertTrue(suggestionsJoignables(emptyList(), emptyMap(), 5).isEmpty())
        assertTrue(suggestionsJoignables(listOf(alice), emptyMap(), 0).isEmpty())
    }

    @Test
    fun derniersContactsPrendLePlusRecentDesDeuxCanaux() {
        val dates = derniersContacts(
            listOf(alice, bob),
            smsParNumero = listOf("034 11 111 11" to 50L, "0341111111" to 10L, "+261342222222" to 70L, "inconnu" to 999L),
            internetParCompte = mapOf("a" to 80L, "z" to 5L),
        )
        assertEquals(80L, dates["a"])
        assertEquals(70L, dates["b"])
    }

    @Test
    fun premierRemplissageNAnnonceRien() {
        val r = nouveauxArrivants(null, listOf(alice, bob))
        assertTrue(r.aAnnoncer.isEmpty())
        assertEquals(setOf("a", "b"), r.connusApres)
    }

    @Test
    fun unNouvelArrivantEstAnnonceUneSeuleFois() {
        val premier = nouveauxArrivants(setOf("a"), listOf(alice, bob))
        assertEquals(listOf("b"), premier.aAnnoncer.map { it.utilisateurId })
        val second = nouveauxArrivants(premier.connusApres, listOf(alice, bob))
        assertTrue(second.aAnnoncer.isEmpty())
    }

    @Test
    fun uneDisparitionPuisUnRetourNEstPasUneNouveaute() {
        val apres = nouveauxArrivants(setOf("a", "b"), listOf(alice))
        assertEquals(setOf("a", "b"), apres.connusApres)
        assertTrue(nouveauxArrivants(apres.connusApres, listOf(alice, bob)).aAnnoncer.isEmpty())
    }

    @Test
    fun unRemplissageEnMasseNAnnonceRienMaisEstRetenu() {
        val beaucoup = (1..5).map { contact("n$it", "N$it", "+26134000000$it") }
        val r = nouveauxArrivants(setOf("a"), listOf(alice) + beaucoup)
        assertTrue(r.aAnnoncer.isEmpty())
        assertEquals(6, r.connusApres.size)
    }
}
