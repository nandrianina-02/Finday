package com.finday.app

import com.finday.app.core.util.Operator
import com.finday.app.data.recharge.CardColors
import com.finday.app.data.recharge.ScanTimer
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
    fun lectureStableTolereUneLectureParasite() {
        // Une lecture fausse au milieu ne remet plus le compte à zéro.
        val s = StableReading(3)
        assertNull(s.offer("A"))
        assertNull(s.offer("A"))
        assertNull(s.offer("X"))
        assertEquals("A", s.offer("A"))
        // Les lectures vides sont ignorées.
        s.reset()
        assertNull(s.offer("B"))
        assertNull(s.offer(null))
        assertNull(s.offer("B"))
        assertNull(s.offer(null))
        assertEquals("B", s.offer("B"))
    }

    @Test
    fun lectureStableRefuseDeuxVersionsQuiAlternent() {
        val s = StableReading(3)
        assertNull(s.offer("A"))
        assertNull(s.offer("B"))
        assertNull(s.offer("A"))
        assertNull(s.offer("B"))
        // 3 contre 2 : trop proche pour envoyer sans confirmation.
        assertNull(s.offer("A"))
        // Une lecture de plus tranche : 4 contre 2.
        assertEquals("A", s.offer("A"))
    }

    @Test
    fun lectureStableOublieLesVieillesLectures() {
        val s = StableReading(3, window = 4)
        assertNull(s.offer("A"))
        assertNull(s.offer("A"))
        assertNull(s.offer("B"))
        assertNull(s.offer("C"))
        assertNull(s.offer("D"))
        // Les deux premiers « A » sont sortis de la fenêtre de 4 lectures.
        assertNull(s.offer("A"))
    }

    @Test
    fun marqueRapideParCouleurEtLongueur() {
        assertEquals(Operator.AIRTEL, RechargeCode.brandFromColorAndLength(Operator.AIRTEL, 15))
        assertEquals(Operator.YAS, RechargeCode.brandFromColorAndLength(Operator.YAS, 14))
        // Couleur et longueur discordent, ou pas de couleur (Orange) : on lit le texte.
        assertNull(RechargeCode.brandFromColorAndLength(Operator.AIRTEL, 14))
        assertNull(RechargeCode.brandFromColorAndLength(Operator.YAS, 15))
        assertNull(RechargeCode.brandFromColorAndLength(null, 14))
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

class ScanTimerTest {
    @Test
    fun resumeSansChiffreDeCarte() {
        var t = 0L
        val timer = ScanTimer { t }
        t = 700; timer.imageRecue()
        t = 900; timer.imageRecue() // seule la première compte
        t = 2000; timer.codeVu()
        timer.lecture(300); timer.lecture(500)
        t = 2800; timer.codeConfirme()
        timer.operateur("couleur", 4)
        t = 4000
        val r = timer.resume(1200)
        assertEquals(
            "1re image=700ms, code vu a=2000ms, confirme apres=800ms (lectures=2 moy=400ms max=500ms), " +
                "operateur=couleur 4ms, verification=1200ms, envoi apres=2000ms depuis le code vu",
            r,
        )
    }

    @Test
    fun resumeAvantToute_lecture() {
        val r = ScanTimer { 0L }.resume(1200)
        assertTrue(r.contains("code vu a=-1ms"))
        assertTrue(r.contains("lectures=0 moy=0ms"))
    }
}
