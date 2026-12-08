package com.finday.app

import com.finday.app.unichat.lireInfosGroupe
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lecture du groupe renvoyé par le serveur (forme Groupe de packages/shared). */
class InfosGroupeTest {

    private fun groupe(json: String) = lireInfosGroupe(Json.parseToJsonElement(json).jsonObject)

    @Test
    fun lesMembresSontClassesMoiPuisAdminsPuisParNom() {
        val g = groupe(
            """{"id":"g1","nom":"Famille","moiAdmin":true,"moiMembre":true,"membres":[
                {"id":"u3","nom":"Zo","pseudo":"zo","role":"membre","estSoi":false},
                {"id":"u2","nom":"Bao","pseudo":null,"role":"admin","estSoi":false},
                {"id":"u1","nom":"Moi","pseudo":"moi","role":"admin","estSoi":true},
                {"id":"u4","nom":"Aina","pseudo":"aina","role":"membre","estSoi":false}]}""",
        )
        assertEquals("Famille", g.nom)
        assertEquals(listOf("u1", "u2", "u4", "u3"), g.membres.map { it.id })
        assertTrue(g.moiAdmin)
        assertTrue(g.membres.first { it.id == "u2" }.admin)
        assertFalse(g.membres.first { it.id == "u4" }.admin)
    }

    @Test
    fun unGroupeQuittePasseEnNonMembre() {
        val g = groupe("""{"id":"g1","nom":"Anciens","moiAdmin":false,"moiMembre":false,"membres":[]}""")
        assertFalse(g.moiMembre)
        assertTrue(g.membres.isEmpty())
    }

    @Test
    fun champsAbsentsPrennentUneValeurNeutre() {
        val g = groupe("""{"id":"g1","membres":[{"id":"u1","estSoi":true},{"nom":"sans identifiant"}]}""")
        assertEquals("", g.nom)
        assertEquals(1, g.membres.size)
        assertFalse(g.moiAdmin)
        // Pas de moiMembre : la présence dans la liste fait foi.
        assertTrue(g.moiMembre)
    }
}
