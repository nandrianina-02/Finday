package com.finday.app

import com.finday.app.core.util.Category
import com.finday.app.data.sms.Conversation
import com.finday.app.data.sms.EtatConversation
import com.finday.app.ui.messages.fusionnerInternet
import com.finday.app.unichat.ConversationInternet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** L'aperçu et l'échec de la liste viennent du dernier message, jamais d'un ancien envoi raté. */
class EtatConversationTest {

    @Test
    fun unAncienEchecNeMarquePasLaConversation() {
        // Échec à t=1000, puis des messages jusqu'à t=9000 : le fil est « récent », pas en échec.
        assertFalse(EtatConversation.enEchec(dateDernierMessage = 9_000L, dateDernierEchec = 1_000L))
    }

    @Test
    fun lEchecDuDernierMessageMarqueLaConversation() {
        assertTrue(EtatConversation.enEchec(dateDernierMessage = 9_000L, dateDernierEchec = 9_000L))
        // Date MMS arrondie à la seconde.
        assertTrue(EtatConversation.enEchec(dateDernierMessage = 9_500L, dateDernierEchec = 9_000L))
    }

    @Test
    fun sansEchecPasDErreur() {
        assertFalse(EtatConversation.enEchec(9_000L, null))
    }

    private fun sms(date: Long, echec: Boolean) = Conversation(
        threadId = 1, addresses = listOf("+261341234567"), title = "Test", contactId = null, photoUri = null,
        snippet = "dernier sms", date = date, unread = 1, messageCount = 3, pinned = false, archived = false,
        spam = false, category = Category.PERSONAL, isUnknown = false, hasError = echec, hasAttachment = true, draft = null,
    )

    private fun internet(date: Long, echec: Boolean = false) = ConversationInternet(
        utilisateurId = "u1", nom = "Test", dernierTexte = "dernier message internet", date = date, nonLus = 2,
        dernierSortant = true, dernierEnEchec = echec,
    )

    @Test
    fun unMessageInternetPlusRecentRemplaceApercuDateEtEchec() {
        val fusion = fusionnerInternet(sms(date = 1_000L, echec = true), internet(date = 5_000L))
        assertEquals("dernier message internet", fusion.snippet)
        assertEquals(5_000L, fusion.date)
        assertFalse(fusion.hasError)
        assertFalse(fusion.hasAttachment)
        assertEquals(3, fusion.unread)
    }

    @Test
    fun unSmsPlusRecentGardeSonApercuEtSonEchec() {
        val fusion = fusionnerInternet(sms(date = 9_000L, echec = true), internet(date = 5_000L))
        assertEquals("dernier sms", fusion.snippet)
        assertTrue(fusion.hasError)
        assertEquals(3, fusion.unread)
    }

    @Test
    fun unEchecInternetRecentMarqueLaConversation() {
        val fusion = fusionnerInternet(sms(date = 1_000L, echec = false), internet(date = 5_000L, echec = true))
        assertTrue(fusion.hasError)
    }
}
