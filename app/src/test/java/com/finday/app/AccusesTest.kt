package com.finday.app

import com.finday.app.unichat.donnees.appliquerAccuse
import com.finday.app.unichat.donnees.entier
import com.finday.app.unichat.donnees.texteOuNul
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Les accusés de remise et de lecture gardent leur date pour l'écran de détails. */
class AccusesTest {

    private fun message(etat: String) = JsonObject(mapOf("id" to JsonPrimitive("m1"), "etat" to JsonPrimitive(etat)))

    @Test
    fun remiseEnregistreSaDate() {
        val m = appliquerAccuse(message("envoye"), "remis", 2_000L)
        assertEquals("remis", m.texteOuNul("etat"))
        assertEquals(2_000L, m.entier("remisLe"))
        assertNull(m.entier("luLe"))
    }

    @Test
    fun lectureEnregistreSaDateEtValentRemiseSiAbsente() {
        val m = appliquerAccuse(message("envoye"), "lu", 5_000L)
        assertEquals("lu", m.texteOuNul("etat"))
        assertEquals(5_000L, m.entier("remisLe"))
        assertEquals(5_000L, m.entier("luLe"))
    }

    @Test
    fun uneRemiseTardiveNeFaitPasReculerEtNeRemplacePasLesDates() {
        val lu = appliquerAccuse(appliquerAccuse(message("envoye"), "remis", 2_000L), "lu", 5_000L)
        val apres = appliquerAccuse(lu, "remis", 9_000L)
        assertEquals("lu", apres.texteOuNul("etat"))
        assertEquals(2_000L, apres.entier("remisLe"))
        assertEquals(5_000L, apres.entier("luLe"))
    }
}
