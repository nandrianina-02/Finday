package com.finday.app

import com.finday.app.core.util.Emojis
import com.finday.app.core.util.FamilleEmoji
import com.finday.app.core.util.PosesEmoji
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun decoupageUnParEmoji() {
        assertEquals(listOf(rire, famille, pouceFonce), Emojis.decouper("$rire $famille$pouceFonce"))
        assertEquals(listOf(drapeauMadagascar), Emojis.decouper(drapeauMadagascar))
        assertNull(Emojis.decouper("ok $pouce"))
    }

    @Test
    fun nomsNotoAvecEtSansVs16() {
        assertEquals(listOf("2764_fe0f", "2764"), Emojis.codesNoto(coeur))
        assertEquals(listOf("1f44d_1f3fe"), Emojis.codesNoto(pouceFonce))
        assertEquals(listOf("1f602"), Emojis.codesNoto(rire))
    }

    @Test
    fun famillesSelonLaForme() {
        assertEquals(FamilleEmoji.COEUR, Emojis.famille(coeur))
        assertEquals(FamilleEmoji.RIRE, Emojis.famille(rire))
        assertEquals(FamilleEmoji.MAIN, Emojis.famille(pouceFonce))
        assertEquals(FamilleEmoji.AUTRE, Emojis.famille(drapeauMadagascar))
    }

    @Test
    fun posesRevenuesAuReposEnFin() {
        for (f in FamilleEmoji.entries) {
            val fin = PosesEmoji.pose(f, PosesEmoji.DUREE)
            assertEquals(1f, fin.echelleX, 0.001f)
            assertEquals(1f, fin.echelleY, 0.001f)
            assertEquals(0f, fin.angle, 0.001f)
            assertEquals(0f, fin.decalageY, 0.001f)
        }
        // L'entr\u00E9e part invisible, puis l'\u00E9moji est pleinement visible.
        assertEquals(0f, PosesEmoji.pose(FamilleEmoji.AUTRE, 0f, entree = true).opacite, 0.001f)
        assertEquals(1f, PosesEmoji.pose(FamilleEmoji.AUTRE, 1f, entree = true).opacite, 0.001f)
    }

    @Test
    fun chaqueFamilleBougeAutrement() {
        val poses = FamilleEmoji.entries.map { f ->
            listOf(0.4f, 1.1f, 1.9f).map { PosesEmoji.pose(f, it) }
        }
        assertEquals(poses.size, poses.toSet().size)
        // Et elles bougent vraiment pendant les trois secondes.
        for (f in FamilleEmoji.entries) {
            val milieu = (1..28).map { PosesEmoji.pose(f, it / 10f) }
            assertTrue("$f immobile", milieu.any { it != PosesEmoji.REPOS.copy(pivotY = it.pivotY) })
        }
    }
}
