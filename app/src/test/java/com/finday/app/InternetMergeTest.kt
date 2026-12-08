package com.finday.app

import com.finday.app.ui.messages.numeroRattache
import org.junit.Assert.assertEquals
import org.junit.Test

/** Un contact à deux numéros (double SIM) : sa conversation Internet suit le fil SMS le plus récent. */
class InternetMergeTest {

    private val sim1 = "+261341234567"
    private val sim2 = "+261331234567"

    @Test
    fun filSmsLePlusRecentPorteLaConversation() {
        val dates = mapOf("341234567" to 1_000L, "331234567" to 2_000L)
        assertEquals(sim2, numeroRattache(listOf(sim1, sim2), dates))
        assertEquals(sim1, numeroRattache(listOf(sim1, sim2), mapOf("341234567" to 5_000L, "331234567" to 2_000L)))
    }

    @Test
    fun unSeulFilSmsSuffit() {
        assertEquals(sim2, numeroRattache(listOf(sim1, sim2), mapOf("331234567" to 10L)))
    }

    @Test
    fun sansFilSmsLeChoixResteStable() {
        // Quel que soit l'ordre d'arrivée des numéros, le même est retenu.
        assertEquals(sim2, numeroRattache(listOf(sim1, sim2), emptyMap()))
        assertEquals(sim2, numeroRattache(listOf(sim2, sim1), emptyMap()))
    }

    @Test
    fun unSeulNumero() {
        assertEquals(sim1, numeroRattache(listOf(sim1), emptyMap()))
    }
}
