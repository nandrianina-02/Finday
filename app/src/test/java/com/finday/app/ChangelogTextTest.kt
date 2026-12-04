package com.finday.app

import com.finday.app.core.update.ChangelogText
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class ChangelogTextTest {
    @Test
    fun lignes() {
        assertEquals(listOf("a", "b"), ChangelogText.lines("a\n\n  b  \n"))
        assertEquals(emptyList<String>(), ChangelogText.lines(""))
        assertEquals(listOf("un seul"), ChangelogText.lines("un seul"))
    }

    @Test
    fun dates() {
        assertEquals("4 décembre 2026", ChangelogText.date("2026-12-04", Locale.FRENCH))
        assertEquals("4 December 2026", ChangelogText.date("2026-12-04", Locale.ENGLISH))
        // Date illisible : rendue telle quelle, sans planter.
        assertEquals("bientôt", ChangelogText.date("bientôt", Locale.FRENCH))
        assertEquals("2026-13-40", ChangelogText.date("2026-13-40", Locale.FRENCH))
    }
}
