package com.finday.app

import com.finday.app.data.birthdays.BirthDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class BirthdaysTest {
    @Test
    fun lecture() {
        assertEquals(BirthDate(5, 12, 1990), BirthDate.parse("1990-05-12"))
        assertEquals(BirthDate(5, 12, null), BirthDate.parse("--05-12"))
        assertEquals(BirthDate(5, 12, null), BirthDate.parse("--0512"))
        assertEquals(BirthDate(5, 12, 1990), BirthDate.parse("19900512"))
        assertEquals(BirthDate(5, 12, null), BirthDate.parse("1604-05-12"))
        assertNull(BirthDate.parse("1990-02-31"))
        assertNull(BirthDate.parse("bientôt"))
    }

    @Test
    fun ecriture() {
        assertEquals("1990-05-12", BirthDate(5, 12, 1990).encode())
        assertEquals("--05-12", BirthDate(5, 12).encode())
    }

    @Test
    fun prochaineDate() {
        val aujourdhui = LocalDate.of(2026, 12, 2)
        assertEquals(0, BirthDate(12, 2).daysUntil(aujourdhui))
        assertEquals(1, BirthDate(12, 3).daysUntil(aujourdhui))
        assertEquals(LocalDate.of(2027, 12, 1), BirthDate(12, 1).next(aujourdhui))
        assertEquals(36, BirthDate(12, 3, 1990).ageAtNext(aujourdhui))
        assertNull(BirthDate(12, 3).ageAtNext(aujourdhui))
        // 29 février fêté le 28 en 2027.
        assertEquals(LocalDate.of(2027, 2, 28), BirthDate(2, 29, 2000).next(aujourdhui))
    }
}
