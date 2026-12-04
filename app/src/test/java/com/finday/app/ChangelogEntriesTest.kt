package com.finday.app

import com.finday.app.core.update.Changelog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ChangelogEntriesTest {
    @Test
    fun entreesDuPlusRecentAuPlusAncien() {
        val dates = Changelog.entries.map { LocalDate.parse(it.date) }
        assertTrue(dates.isNotEmpty())
        // Dates toutes différentes : elles servent de clé de ligne dans la liste.
        assertEquals(dates.distinct(), dates)
        assertEquals(dates.sortedDescending(), dates)
    }
}
