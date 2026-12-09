package com.finday.app

import com.finday.app.unichat.DELAI_MODIFICATION_MS
import com.finday.app.unichat.GroupeReaction
import com.finday.app.unichat.extraitCitation
import com.finday.app.unichat.modifiableDansLeDelai
import com.finday.app.unichat.regrouperReactions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionsMessageTest {

    @Test
    fun fenetreDeModificationEstDeQuinzeMinutes() {
        val envoye = 1_000_000L
        assertTrue(modifiableDansLeDelai(envoye, envoye))
        assertTrue(modifiableDansLeDelai(envoye, envoye + DELAI_MODIFICATION_MS))
        assertFalse(modifiableDansLeDelai(envoye, envoye + DELAI_MODIFICATION_MS + 1))
        assertEquals(15 * 60 * 1000L, DELAI_MODIFICATION_MS)
    }

    @Test
    fun horlogeEnAvanceResteModifiable() {
        assertTrue(modifiableDansLeDelai(5_000_000L, 4_000_000L))
    }

    @Test
    fun reactionsRegroupeesParCaractere() {
        val groupes = regrouperReactions(mapOf("a" to "x", "b" to "y", "c" to "x"), moi = "z")
        assertEquals(listOf(GroupeReaction("x", 2, false), GroupeReaction("y", 1, false)), groupes)
    }

    @Test
    fun maReactionEstReperee() {
        val groupes = regrouperReactions(mapOf("a" to "x", "moi" to "y"), moi = "moi")
        assertEquals(listOf(GroupeReaction("x", 1, false), GroupeReaction("y", 1, true)), groupes)
    }

    @Test
    fun reactionRetireeOuVideEstIgnoree() {
        val groupes = regrouperReactions(mapOf("a" to null, "b" to "", "c" to "x"), moi = "a")
        assertEquals(listOf(GroupeReaction("x", 1, false)), groupes)
        assertTrue(regrouperReactions(emptyMap(), "a").isEmpty())
    }

    @Test
    fun citationRamenneLesEspacesAUn() {
        assertEquals("un deux trois", extraitCitation("  un\n\ndeux \t trois  "))
    }

    @Test
    fun citationCourteResteIntacte() {
        assertEquals("Bonjour", extraitCitation("Bonjour"))
    }

    @Test
    fun citationLongueEstCoupee() {
        val long = "a".repeat(500)
        assertEquals(200, extraitCitation(long).length)
        assertEquals("abc", extraitCitation("abcdef", limite = 3))
    }

    @Test
    fun citationNeScindePasUnePaireDeSubstituts() {
        // Un caractère hors du plan de base occupe deux unités : la coupe ne doit pas en garder la moitié.
        val hors = String(Character.toChars(0x1F44D))
        val coupe = extraitCitation("ab$hors", limite = 3)
        assertEquals("ab", coupe)
    }
}
