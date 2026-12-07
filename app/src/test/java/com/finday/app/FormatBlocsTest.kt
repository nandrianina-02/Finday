package com.finday.app

import com.finday.app.sync.AppelSource
import com.finday.app.sync.ConversationSource
import com.finday.app.sync.FormatBlocs
import com.finday.app.sync.MessageSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatBlocsTest {
    private val cle = ByteArray(32) { it.toByte() }

    @Test
    fun identifiantDeConversation() {
        // HMAC-SHA256 de « +261341234567 » sous la clé 00 01 … 1f ; le numéro local se normalise.
        assertEquals("1db77ecc448d80c6", FormatBlocs.identifiantConversation(listOf("034 12 345 67"), cle))
        // Adresses triées, jointes par une virgule, l'expéditeur alphanumérique tel quel.
        assertEquals("32d9d59c94ad14ef", FormatBlocs.identifiantConversation(listOf("Airtel", "+261341234567"), cle))
        // Ce n'est pas l'empreinte nue, que le serveur pourrait retrouver.
        assertTrue(FormatBlocs.identifiantConversation(listOf("+261341234567"), cle) != "5d3c9daad2da199c")
    }

    @Test
    fun blocsMensuelsEtIndex() {
        val maintenant = System.currentTimeMillis()
        val depuis = FormatBlocs.debutFenetre(maintenant)
        val m = MessageSource("s1", maintenant, 'r', "Bonjour", false, null)
        val blocs = FormatBlocs.blocsSms(listOf(ConversationSource(listOf("0341234567"), maintenant, "Bonjour", 1, listOf(m))), depuis, cle)
        val c = FormatBlocs.identifiantConversation(listOf("+261341234567"), cle)
        val noms = blocs.map { it.bloc }
        assertTrue("index" in noms)
        assertTrue("$c-${FormatBlocs.mois(maintenant)}" in noms)
    }

    @Test
    fun grosMoisDecoupeEnPlusieursBlocs() {
        val maintenant = System.currentTimeMillis()
        val texte = "x".repeat(10_000)
        val messages = (1..80).map { MessageSource("s$it", maintenant - it, 'e', texte, false, null) }
        val blocs = FormatBlocs.blocsSms(listOf(ConversationSource(listOf("+261341234567"), maintenant, "x", 0, messages)), FormatBlocs.debutFenetre(maintenant), cle)
        val mensuels = blocs.filter { it.bloc != "index" }
        assertTrue(mensuels.size >= 2)
        assertTrue(mensuels.all { it.json.toByteArray().size <= FormatBlocs.TAILLE_CLAIRE_MAX })
        assertTrue(mensuels.any { it.bloc.endsWith("-2") })
    }

    @Test
    fun appelsParMois() {
        val maintenant = System.currentTimeMillis()
        val blocs = FormatBlocs.blocsAppels(listOf(AppelSource("a1", "0341234567", maintenant, 64, 'r')), FormatBlocs.debutFenetre(maintenant))
        assertEquals(listOf(FormatBlocs.mois(maintenant)), blocs.map { it.bloc })
        assertTrue(blocs.single().json.contains("+261341234567"))
    }
}
