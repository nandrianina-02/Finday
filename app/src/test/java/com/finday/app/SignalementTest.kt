package com.finday.app

import com.finday.app.unichat.MotifSignalement
import com.finday.app.unichat.donnees.DemandeBlocage
import com.finday.app.unichat.donnees.DemandeSignalement
import com.finday.app.unichat.donnees.JsonUniChat
import com.finday.app.unichat.donnees.MessageSignale
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Le serveur valide blocages et signalements avec des schémas stricts
 * (packages/shared/src/moderation.ts d'UniChat) : une clé de trop, ou un
 * null là où il attend une absence, et la requête est refusée.
 */
class SignalementTest {

    private fun json(d: DemandeSignalement): JsonObject =
        JsonUniChat.parseToJsonElement(JsonUniChat.encodeToString(DemandeSignalement.serializer(), d)).jsonObject

    @Test
    fun sansDetailsLaCleEstAbsente() {
        val o = json(DemandeSignalement("personne", "cible", MotifSignalement.SPAM.code, emptyList(), bloquer = false))
        assertEquals(setOf("type", "cible", "motif", "messages", "bloquer"), o.keys)
        assertEquals("spam", o["motif"]!!.jsonPrimitive.content)
        assertEquals("false", o["bloquer"]!!.jsonPrimitive.content)
    }

    @Test
    fun messagesJointsDansLaFormeAttendue() {
        val m = MessageSignale("id", "cible", "texte", 12L)
        val o = json(DemandeSignalement("personne", "cible", "autre", listOf(m), bloquer = true, details = "Précision"))
        val joint = o["messages"]!!.jsonArray.single().jsonObject
        assertEquals(setOf("id", "de", "texte", "le"), joint.keys)
        assertEquals("Précision", o["details"]!!.jsonPrimitive.content)
    }

    @Test
    fun blocageNeContientQueLIdentifiant() {
        val o = JsonUniChat.parseToJsonElement(JsonUniChat.encodeToString(DemandeBlocage.serializer(), DemandeBlocage("x"))).jsonObject
        assertEquals(setOf("id"), o.keys)
    }

    @Test
    fun codesDesMotifsAlignesSurLeServeur() {
        assertEquals(
            listOf("spam", "harcelement", "inapproprie", "usurpation", "autre"),
            MotifSignalement.entries.map { it.code },
        )
        assertFalse(MotifSignalement.entries.any { it.code.isBlank() })
    }
}
