package com.finday.app

import com.finday.app.data.contacts.Contact
import com.finday.app.data.contacts.ContactPhone
import com.finday.app.ui.calls.suggestions
import org.junit.Assert.assertEquals
import org.junit.Test

class DialerSuggestionsTest {
    private fun contact(id: Long, name: String, vararg numeros: String) = Contact(
        id = id, lookupKey = "k$id", name = name, photoUri = null, starred = false,
        phones = numeros.map { ContactPhone(it, 2, null, false) },
    )

    @Test
    fun uneLigneParContactEtCleUnique() {
        val liste = listOf(
            contact(1, "Alice", "034 12 345 67", "034 12 000 00"),
            contact(1, "Alice", "034 12 345 67"),
            contact(2, "Adam", "032 00 000 00"),
        )
        for (saisie in listOf("03", "23", "2", "0")) {
            val ids = suggestions(saisie, liste).map { it.contact.id }
            assertEquals("saisie $saisie", ids.distinct(), ids)
        }
    }

    @Test
    fun rechercheParNomAuClavier() {
        val liste = listOf(contact(5, "Bob", "032 11 111 11"))
        assertEquals(listOf(5L), suggestions("26", liste).map { it.contact.id })
    }
}
