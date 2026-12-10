package com.finday.app

import com.finday.app.core.util.Operator
import com.finday.app.data.recharge.CardColors
import com.finday.app.data.recharge.LigneLue
import com.finday.app.data.recharge.OffreYas
import com.finday.app.data.recharge.ScanTimer
import com.finday.app.data.recharge.RechargeCode
import com.finday.app.data.recharge.StableReading
import com.finday.app.data.recharge.UsageAirtel
import com.finday.app.data.recharge.Zone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RechargeCodeTest {
    @Test
    fun reponseGardeeSansLeCode() {
        // Un message d'erreur qui répète le code : masqué, groupé ou non.
        assertEquals("Le code ••• est invalide.", RechargeCode.reponseSansCode("Le code 12345678901234 est invalide."))
        assertEquals("Code ••• déjà utilisé", RechargeCode.reponseSansCode("Code 12345 12345 12345 déjà utilisé"))
        // Montants, soldes, dates et numéros restent lisibles.
        val succes = "Rechargement de 1 000 Ar reussi. Solde : 12 500 Ar, valable jusqu'au 31/12/2026. Info : 034 12 345 67"
        assertEquals(succes, RechargeCode.reponseSansCode(succes))
        assertEquals("", RechargeCode.reponseSansCode("  "))
    }

    @Test
    fun lectureDouteuseDemandeUneLectureDePlus() {
        assertEquals(2, RechargeCode.lecturesExigees(0.95f))
        assertEquals(2, RechargeCode.lecturesExigees(RechargeCode.CONFIANCE_SURE))
        assertEquals(3, RechargeCode.lecturesExigees(0.5f))
        // Deux lectures identiques mais douteuses : rien ne part avant la troisième.
        val s = StableReading(2)
        assertNull(s.offer("A", exiger = 3))
        assertNull(s.offer("A", exiger = 3))
        assertEquals("A", s.offer("A", exiger = 3))
        // Lectures sûres : deux suffisent.
        s.reset()
        assertNull(s.offer("B", exiger = 2))
        assertEquals("B", s.offer("B", exiger = 2))
    }

    @Test
    fun codeLuAvecSaConfiance() {
        val cadre = Zone(gauche = 50f, haut = 300f, droite = 650f, bas = 400f)
        val ligne = LigneLue("01234567890123", 100f, 330f, 600f, 370f, confiance = 0.6f)
        val lu = RechargeCode.codeLu(listOf(ligne), cadre, Operator.YAS)
        assertEquals("01234567890123", lu?.code)
        assertEquals(0.6f, lu?.confiance ?: 0f, 0.0001f)
    }

    // Lignes telles que les rend la lecture, chiffres inventés (jamais un vrai code).
    @Test
    fun candidatsParLigne() {
        val quinze = setOf(15)
        val quatorze = setOf(14)
        // Airtel : trois groupes de cinq.
        assertEquals(listOf("123451234512345"), RechargeCode.candidats("12345 12345 12345", quinze))
        // Yas : code et numéro de série (12 chiffres) sur la même ligne.
        assertEquals(listOf("01234567890123"), RechargeCode.candidats("01234567890123 801234567890", quatorze))
        // Confusions de lecture corrigées dans un mot de chiffres.
        assertEquals(listOf("01234567890123"), RechargeCode.candidats("O1234S6789Ol23", quatorze))
        // Les numéros de série n'ont jamais la longueur d'un code.
        assertTrue(RechargeCode.candidats("3326000000000000", quinze).isEmpty())
        assertTrue(RechargeCode.candidats("10000000000000006", quatorze).isEmpty())
        // Un mot qui n'est pas un nombre coupe la suite.
        assertTrue(RechargeCode.candidats("1234567 Internet 1234567", quatorze).isEmpty())
        assertTrue(RechargeCode.candidats("Tsindrio ny : #321* tarehimarika 14 # OK/Envoyer", quatorze).isEmpty())
    }

    @Test
    fun chiffresDUnMot() {
        assertEquals("08", RechargeCode.chiffres("08"))
        assertEquals("68083", RechargeCode.chiffres("68O83"))
        assertNull(RechargeCode.chiffres("Internet"))
        assertNull(RechargeCode.chiffres("OK"))
        assertNull(RechargeCode.chiffres("08/02/29"))
        assertNull(RechargeCode.chiffres("#321*"))
    }

    @Test
    fun longueurSelonOperateur() {
        assertEquals(setOf(15), RechargeCode.longueursAttendues(Operator.AIRTEL))
        assertEquals(setOf(14), RechargeCode.longueursAttendues(Operator.YAS))
        assertEquals(setOf(14), RechargeCode.longueursAttendues(Operator.ORANGE))
        assertEquals(setOf(14, 15), RechargeCode.longueursAttendues(null))
    }

    @Test
    fun marqueTexteEtCouleur() {
        assertEquals(Operator.YAS, RechargeCode.marque(null, Operator.YAS))
        assertEquals(Operator.ORANGE, RechargeCode.marque(Operator.ORANGE, null))
        assertEquals(Operator.AIRTEL, RechargeCode.marque(Operator.AIRTEL, Operator.AIRTEL))
        // Texte et couleur se contredisent : on ne conclut pas.
        assertNull(RechargeCode.marque(Operator.YAS, Operator.AIRTEL))
    }

    @Test
    fun codeViseDansLeCadre() {
        val cadre = Zone(gauche = 50f, haut = 300f, droite = 650f, bas = 400f)
        fun ligne(texte: String, y: Float) = LigneLue(texte, 100f, y - 20f, 600f, y + 20f)
        // Deux cartes Yas attachées : le code du cadre, pas celui de la carte voisine.
        val deuxCartes = listOf(ligne("01234567890123 801234567890", 350f), ligne("99999999999999 801234567891", 650f))
        assertEquals("01234567890123", RechargeCode.codeVise(deuxCartes, cadre, Operator.YAS))
        // Carte un peu haute : tolérée à moins d'une hauteur de cadre.
        assertEquals("01234567890123", RechargeCode.codeVise(listOf(ligne("01234567890123", 230f)), cadre, Operator.YAS))
        // Trop loin du cadre : rien.
        assertNull(RechargeCode.codeVise(listOf(ligne("01234567890123", 100f)), cadre, Operator.YAS))
        // Carte Airtel : le numéro de série (16 chiffres) n'est jamais pris pour le code.
        val airtel = listOf(ligne("12345 12345 12345", 360f), ligne("3326000000000000", 420f))
        assertEquals("123451234512345", RechargeCode.codeVise(airtel, cadre, Operator.AIRTEL))
        assertNull(RechargeCode.codeVise(listOf(ligne("3326000000000000", 350f)), cadre, Operator.AIRTEL))
        // Opérateur Yas connu : un code de 15 chiffres est refusé.
        assertNull(RechargeCode.codeVise(listOf(ligne("12345 12345 12345", 350f)), cadre, Operator.YAS))
    }

    @Test
    fun rechargesAirtel() {
        assertEquals("*888*123451234512345#", RechargeCode.ussd(UsageAirtel.CREDIT.modele, "123451234512345"))
        assertEquals("*313*123451234512345#", RechargeCode.ussd(UsageAirtel.APPELS.modele, "123451234512345"))
        assertEquals("*230*123451234512345#", RechargeCode.ussd(UsageAirtel.INTERNET.modele, "123451234512345"))
        UsageAirtel.entries.forEach { assertTrue(RechargeCode.isValidTemplate(it.modele)) }
    }

    @Test
    fun offresYas() {
        // Codes donnés pour chaque offre : tous des codes USSD complets, sans code de carte.
        OffreYas.entries.forEach { assertTrue(RechargeCode.isUssd(it.ussd)) }
        assertEquals("#322*64#", OffreYas.YELLOW_ONE.ussd)
        assertEquals("#322*21#", OffreYas.MORA_ONE.ussd)
        // Seules Yellow One et Yellow 500 demandent une validation (« 1 »).
        assertEquals(setOf(OffreYas.YELLOW_ONE, OffreYas.YELLOW_500), OffreYas.entries.filter { it.aValider }.toSet())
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
