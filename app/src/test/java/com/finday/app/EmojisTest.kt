package com.finday.app

import com.finday.app.core.util.Emojis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Les émojis sont écrits par leurs codes : aucun émoji dans les sources. */
class EmojisTest {
    private val rire = "\uD83D\uDE02"
    private val pouce = "\uD83D\uDC4D"
    private val pouceFonce = "\uD83D\uDC4D\uD83C\uDFFE"
    private val coeur = "\u2764\uFE0F"
    private val famille = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
    private val drapeauMadagascar = "\uD83C\uDDF2\uD83C\uDDEC"
    private val toucheUn = "1\uFE0F\u20E3"

    @Test
    fun emojiSeul() {
        assertEquals(1, Emojis.enGrand(rire))
        assertEquals(1, Emojis.enGrand("  $pouce \n"))
        assertEquals(1, Emojis.enGrand(coeur))
    }

    @Test
    fun sequencesComptentPourUn() {
        assertEquals(1, Emojis.enGrand(pouceFonce))
        assertEquals(1, Emojis.enGrand(famille))
        assertEquals(1, Emojis.enGrand(drapeauMadagascar))
        assertEquals(1, Emojis.enGrand(toucheUn))
    }

    @Test
    fun quelquesEmojis() {
        assertEquals(2, Emojis.enGrand("$rire$rire"))
        assertEquals(3, Emojis.enGrand("$coeur $pouce $drapeauMadagascar"))
        assertNull(Emojis.enGrand("$rire$rire$rire$rire"))
    }

    @Test
    fun texteAutourRefuse() {
        assertNull(Emojis.enGrand("ok $pouce"))
        assertNull(Emojis.enGrand("$rire!"))
        assertNull(Emojis.enGrand("1"))
        assertNull(Emojis.enGrand("#"))
        assertNull(Emojis.enGrand(""))
        assertNull(Emojis.enGrand("   "))
        // Présentation texte demandée explicitement : reste en bulle.
        assertNull(Emojis.enGrand("\u2764\uFE0E"))
    }
}
