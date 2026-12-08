package com.finday.app

import com.finday.app.unichat.AdresseInterne
import com.finday.app.unichat.NotificationsInternet
import com.finday.app.unichat.ReglagesInternet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Réglages partagés des discussions Internet et notifications : la logique pure. */
class ReglagesInternetTest {

    @Test
    fun uneAdresseDeGroupeDonneLIdentifiantDuWeb() {
        assertEquals("g:equipe", ReglagesInternet.conversationDeCle(AdresseInterne.groupe("equipe"), "moi"))
    }

    @Test
    fun uneDiscussionADeuxTrieLesIdentifiantsCommeLeWeb() {
        assertEquals("d:ami:moi", ReglagesInternet.conversationDeCle(AdresseInterne.compte("ami"), "moi"))
        assertEquals("d:ami:zoe", ReglagesInternet.conversationDeCle(AdresseInterne.compte("ami"), "zoe"))
        assertEquals("d:aa:ami", ReglagesInternet.conversationDeCle(AdresseInterne.compte("ami"), "aa"))
    }

    @Test
    fun unNumeroOuUneAdresseVideNeDesignePasDeDiscussion() {
        assertNull(ReglagesInternet.conversationDeCle("+261341234567", "moi"))
        assertNull(ReglagesInternet.conversationDeCle("", "moi"))
    }

    @Test
    fun laSourdineSeBorneALaPlusGrandeDateDuWeb() {
        assertEquals(0L, ReglagesInternet.muetJusqua(0L))
        assertEquals(0L, ReglagesInternet.muetJusqua(-5L))
        assertEquals(1_800_000_000_000L, ReglagesInternet.muetJusqua(1_800_000_000_000L))
        assertEquals(ReglagesInternet.SANS_FIN, ReglagesInternet.muetJusqua(Long.MAX_VALUE))
    }

    @Test
    fun uneNotificationParDiscussionAvecUnIdentifiantStable() {
        val direct = NotificationsInternet.cleDiscussion("ami", null)
        val groupe = NotificationsInternet.cleDiscussion("ami", "equipe")
        assertEquals("d:ami", direct)
        assertEquals("g:equipe", groupe)
        assertEquals(NotificationsInternet.identifiant(direct), NotificationsInternet.identifiant(direct))
        assertNotEquals(NotificationsInternet.identifiant(direct), NotificationsInternet.identifiant(groupe))
        assertTrue(NotificationsInternet.identifiant(direct) in 2_000_000..2_999_999)
    }

    @Test
    fun lesActionsDUneNotificationOntChacuneUnCodeDeRequete() {
        val codes = (0..3).map { NotificationsInternet.codeRequete("d:ami", it) }
        assertEquals(4, codes.toSet().size)
    }

    @Test
    fun laNotificationOuvreLeFilDuNumeroSinonLAdresseInterne() {
        assertEquals(AdresseInterne.compte("ami"), NotificationsInternet.adresseOuverture("ami", emptyList(), emptyMap()))
        assertEquals("+261331234567", NotificationsInternet.adresseOuverture("ami", listOf("+261341234567", "+261331234567"), emptyMap()))
        val dates = mapOf(NotificationsInternet.cleNumero("+261341234567") to 9_000L)
        assertEquals("+261341234567", NotificationsInternet.adresseOuverture("ami", listOf("+261341234567", "+261331234567"), dates))
    }

    @Test
    fun uneReponseVideOuBlancheNePartPas() {
        assertNull(NotificationsInternet.texteReponse(null))
        assertNull(NotificationsInternet.texteReponse("   "))
        assertEquals("D'accord", NotificationsInternet.texteReponse("  D'accord \n"))
    }
}
