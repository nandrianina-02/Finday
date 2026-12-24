package com.finday.app

import com.finday.app.unichat.donnees.HorlogeServeur
import org.junit.Assert.assertEquals
import org.junit.Test

/** Dates du serveur ramenées à l'horloge du téléphone, avant toute réponse datée. */
class HorlogeServeurTest {

    @Test
    fun dateAbsenteOuNulleVautMaintenant() {
        val horloge = HorlogeServeur()
        assertEquals(1_000_000L, horloge.versLocal(0L, 1_000_000L))
        assertEquals(1_000_000L, horloge.versLocal(-5L, 1_000_000L))
    }

    @Test
    fun dateFutureRameneeAMaintenant() {
        assertEquals(1_000_000L, HorlogeServeur().versLocal(1_060_000L, 1_000_000L))
    }

    @Test
    fun dateRecenteInchangeeSansEcartConnu() {
        assertEquals(990_000L, HorlogeServeur().versLocal(990_000L, 1_000_000L))
    }
}
