package com.finday.app

import com.finday.app.core.util.Operator
import com.finday.app.data.recharge.CardColors
import com.finday.app.data.recharge.RechargeCode
import com.finday.app.data.recharge.StableReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RechargeCodeTest {
    @Test
    fun extraction() {
        assertEquals("12345678901234", RechargeCode.extract("1234 5678 9012 34"))
        assertEquals("12345678901234", RechargeCode.extract("Code : 1234-5678-9012-34\n"))
        assertEquals("98765432109876", RechargeCode.extract("Série 42  9876 5432 1098 76"))
        assertNull(RechargeCode.extract("1234"))
        assertNull(RechargeCode.extract(""))
    }

    @Test
    fun formats() {
        assertTrue(RechargeCode.isValidTemplate("*888*{code}#"))
        assertTrue(RechargeCode.isValidTemplate("#321*{code}#"))
        assertTrue(RechargeCode.isValidTemplate("202{code}"))
        assertTrue(RechargeCode.isUssd("#321*{code}#"))
        assertFalse(RechargeCode.isUssd("202{code}"))
        assertFalse(RechargeCode.isValidTemplate("*100#"))
        assertFalse(RechargeCode.isValidTemplate("{code}"))
        assertFalse(RechargeCode.isValidTemplate("abc{code}"))
        assertEquals("20212345678901234", RechargeCode.ussd("202{code}", "12345678901234"))
        assertEquals("*100*12345678901234#", RechargeCode.ussd("*100*{code}#", "12345678901234"))
    }

    @Test
    fun marques() {
        assertEquals(Operator.YAS, RechargeCode.brandOf("CARTE YAS 1000 Ar"))
        assertEquals(Operator.ORANGE, RechargeCode.brandOf("orange recharge"))
        assertEquals(Operator.AIRTEL, RechargeCode.brandOf("AIRTEL"))
        assertNull(RechargeCode.brandOf("carte de recharge"))
    }

    // Textes tels que l'OCR les a rendus sur de vraies cartes (codes retirés).
    @Test
    fun marquesSurVraiesCartes() {
        // Carte Orange : le nom n'est que dans un petit logo, jamais lu.
        val orange = "Kikiso eto (Saar 7 ane\n\n| 'z Codes 14 chutes | & ov OK\nGrattez ici is\n202 Taretenarta 14 \\ na OK"
        assertEquals(Operator.ORANGE, RechargeCode.brandOf(orange))
        // Carte Yas : aucun nom, seulement le format de recharge.
        val yas = "Kikiso moramora ~\nTsindrio ny: #321* Sea as tca 14 # OK/Envoyer\nManan-kery h@: 08/02/29"
        assertEquals(Operator.YAS, RechargeCode.brandOf(yas))
        // Carte Airtel : le « * » est lu comme un guillemet ou un degré.
        val airtel = "Raha Cr\u00e9dit \u201c888\u00b0 jarenimarika miafina # |G\nFampidirana fahana @ alalan'ny Airtel Money"
        assertEquals(Operator.AIRTEL, RechargeCode.brandOf(airtel))
        assertEquals(Operator.AIRTEL, RechargeCode.brandOf("Raha Crédit 888 miafina"))
        assertEquals(Operator.ORANGE, RechargeCode.brandOf("0RANGE"))
    }

    @Test
    fun marqueIndecise() {
        // Un seul mot faible, ou deux marques à égalité : aucune conclusion.
        assertNull(RechargeCode.brandOf("appelez"))
        assertNull(RechargeCode.brandOf("airtel #321"))
        assertNull(RechargeCode.brandOf(null))
        assertNull(RechargeCode.brandOf("   "))
    }

    @Test
    fun marqueParCouleur() {
        assertEquals(Operator.AIRTEL, RechargeCode.brandOfColors(red = 0.5f, yellow = 0f))
        assertEquals(Operator.YAS, RechargeCode.brandOfColors(red = 0f, yellow = 0.4f))
        // Trop peu de couleur (la carte Orange est crème) ou deux couleurs proches.
        assertNull(RechargeCode.brandOfColors(red = 0.05f, yellow = 0.02f))
        assertNull(RechargeCode.brandOfColors(red = 0.3f, yellow = 0.25f))
    }

    @Test
    fun couleursDesPixels() {
        val rouge = IntArray(100) { 0xFFE4202A.toInt() }
        val jaune = IntArray(100) { 0xFFFFC800.toInt() }
        val bois = IntArray(100) { 0xFFB08A60.toInt() }
        val creme = IntArray(100) { 0xFFF3E3D6.toInt() }
        assertEquals(Operator.AIRTEL, CardColors.brandOf(rouge))
        assertEquals(Operator.YAS, CardColors.brandOf(jaune))
        assertNull(CardColors.brandOf(bois))
        assertNull(CardColors.brandOf(creme))
        assertNull(CardColors.brandOf(IntArray(0)))
        // Moitié de la vue en jaune : la carte n'occupe pas tout le cadre.
        val moitie = IntArray(100) { if (it < 50) 0xFFFFC800.toInt() else 0xFF303030.toInt() }
        assertEquals(Operator.YAS, CardColors.brandOf(moitie))
    }

    @Test
    fun lectureStable() {
        val s = StableReading(3)
        assertNull(s.offer("111"))
        assertNull(s.offer("111"))
        assertNull(s.offer("112"))
        assertNull(s.offer("112"))
        assertEquals("112", s.offer("112"))
    }
}
