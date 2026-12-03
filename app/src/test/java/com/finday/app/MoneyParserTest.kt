package com.finday.app

import com.finday.app.data.money.MoneyDirection
import com.finday.app.data.money.MoneyParser
import com.finday.app.data.money.MoneyService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyParserTest {

    @Test
    fun expediteurs() {
        assertEquals(MoneyService.MVOLA, MoneyParser.serviceOf("MVola"))
        assertEquals(MoneyService.MVOLA, MoneyParser.serviceOf("MVola Info"))
        assertEquals(MoneyService.ORANGE_MONEY, MoneyParser.serviceOf("OrangeMoney"))
        assertEquals(MoneyService.AIRTEL_MONEY, MoneyParser.serviceOf("Airtel Money"))
        assertNull(MoneyParser.serviceOf("Airtel"))
        assertNull(MoneyParser.serviceOf("0341234567"))
    }

    @Test
    fun montants() {
        assertEquals(20000.0, MoneyParser.toAmount("20 000")!!, 0.001)
        assertEquals(1000.0, MoneyParser.toAmount("1.000")!!, 0.001)
        assertEquals(12300.0, MoneyParser.toAmount("12 300,00")!!, 0.001)
        assertEquals(84.84, MoneyParser.toAmount("84.84")!!, 0.001)
        assertEquals(1000000.0, MoneyParser.toAmount("1.000.000")!!, 0.001)
    }

    @Test
    fun airtelEnMalgache() {
        val t = MoneyParser.parse(
            MoneyService.AIRTEL_MONEY,
            "Nandefa Ar 100 any @ 337462455. Ny toe-bolanao dia Ar 84.84. Airtel Money dia mankasitraka anao.",
            0L,
        )!!
        assertEquals(MoneyDirection.OUT, t.direction)
        assertEquals(100.0, t.amount!!, 0.001)
        assertEquals(84.84, t.balance!!, 0.001)
        assertEquals("337462455", t.counterpart)
    }

    @Test
    fun mvolaRecu() {
        val t = MoneyParser.parse(
            MoneyService.MVOLA,
            "1/2 Vous avez recu 20 000 Ar de Rakoto (0341234567) le 01/12/26 a 10:20. Votre solde est de 25 500 Ar. Ref: 123",
            0L,
        )!!
        assertEquals(MoneyDirection.IN, t.direction)
        assertEquals(20000.0, t.amount!!, 0.001)
        assertEquals(25500.0, t.balance!!, 0.001)
        assertEquals("0341234567", t.counterpart)
    }

    @Test
    fun orangeEnvoiAvecFrais() {
        val t = MoneyParser.parse(
            MoneyService.ORANGE_MONEY,
            "Vous avez envoye 5 000 Ar a 0321234567. Frais: 100 Ar. Nouveau solde: 12 300,00 Ar.",
            0L,
        )!!
        assertEquals(MoneyDirection.OUT, t.direction)
        assertEquals(5000.0, t.amount!!, 0.001)
        assertEquals(100.0, t.fee!!, 0.001)
        assertEquals(12300.0, t.balance!!, 0.001)
    }

    @Test
    fun ignoreCodesEtPromotions() {
        assertNull(MoneyParser.parse(MoneyService.MVOLA, "Votre code secret de verification est 4821.", 0L))
        assertNull(MoneyParser.parse(MoneyService.MVOLA, "Utilisez / telechargez l'App MVola maintenant.", 0L))
    }
}
