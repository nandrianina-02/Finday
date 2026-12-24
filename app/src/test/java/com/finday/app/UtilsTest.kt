package com.finday.app

import com.finday.app.core.util.Categorizer
import com.finday.app.core.util.Category
import com.finday.app.core.util.Dates
import com.finday.app.core.util.LinkType
import com.finday.app.core.util.Links
import com.finday.app.core.util.Otp
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.core.util.VCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class PhoneNumbersTest {
    @Test
    fun memeLigneQuelleQueSoitLecriture() {
        assertTrue(PhoneNumbers.same("034 12 345 67", "+261341234567"))
        assertTrue(PhoneNumbers.same("+261 34 12 345 67", "0341234567"))
        assertFalse(PhoneNumbers.same("0341234567", "0331234567"))
    }

    @Test
    fun expediteursEtCodes() {
        assertTrue(PhoneNumbers.isAlphanumeric("MVola"))
        assertTrue(PhoneNumbers.isShortCode("321"))
        assertFalse(PhoneNumbers.isShortCode("+261341234567"))
        assertTrue(PhoneNumbers.isUssd("*123#"))
        assertTrue(PhoneNumbers.isUssd("#111*1#"))
        assertFalse(PhoneNumbers.isUssd("123"))
        assertFalse(PhoneNumbers.isDialable("ORANGE"))
    }

    @Test
    fun adressesInternesNeSontJamaisComposables() {
        assertTrue(PhoneNumbers.isInternal("unichat:123e4567-e89b-12d3-a456-426614174000"))
        assertTrue(PhoneNumbers.isInternal("groupe:42"))
        assertFalse(PhoneNumbers.isDialable("unichat:123e4567-e89b-12d3-a456-426614174000"))
        assertFalse(PhoneNumbers.isDialable("groupe:4242"))
        assertFalse(PhoneNumbers.isInternal("+261341234567"))
    }

    @Test
    fun miseEnForme() {
        assertEquals("034 12 345 67", PhoneNumbers.pretty("0341234567"))
        assertEquals("+261 34 12 345 67", PhoneNumbers.pretty("+261341234567"))
        assertEquals("MVola", PhoneNumbers.pretty("MVola"))
    }

    @Test
    fun initiale() {
        assertEquals("M", PhoneNumbers.initial("maman"))
        assertEquals("", PhoneNumbers.initial("+261 34"))
        assertEquals("É", PhoneNumbers.initial("élodie"))
    }
}

class OtpTest {
    @Test
    fun codesCourants() {
        assertEquals("482193", Otp.extract("Votre code de vérification est 482193. Ne le partagez pas."))
        assertEquals("1234", Otp.extract("1234 is your verification code"))
        assertEquals("123456", Otp.extract("Code: 123-456"))
        assertEquals("5521", Otp.extract("Votre code 5521 expire en 2026"))
    }

    @Test
    fun pasDeCodeSansMotCle() {
        assertNull(Otp.extract("Rendez-vous à 1430 devant la gare"))
        assertNull(Otp.extract(null))
    }

    @Test
    fun ignoreLesMontants() {
        assertNull(Otp.extract("Votre code promo: profitez de 5000 Ar de bonus"))
    }
}

class CategorizerTest {
    @Test
    fun classement() {
        assertEquals(Category.PERSONAL, Categorizer.categorize("0341234567", "Tu viens ce soir ?", false))
        assertEquals(Category.PERSONAL, Categorizer.categorize("0341234567", "Ton code est 1234", true))
        assertEquals(Category.CODES, Categorizer.categorize("Google", "G-482193 est votre code de validation Google.", false))
        assertEquals(Category.SERVICES, Categorizer.categorize("MVola", "Vous avez reçu 20 000 Ar de 034...", false))
        assertEquals(
            Category.PROMOTIONS,
            Categorizer.categorize("Airtel", "Promo ! Profitez de 50% de bonus, offre valable jusqu'à dimanche", false),
        )
    }
}

class LinksTest {
    @Test
    fun repereLesElements() {
        val t = "Appelez le 034 12 345 67, tapez *111# ou voyez www.exemple.mg et ecrivez a contact@exemple.mg"
        val types = Links.find(t).map { it.type }
        assertTrue(LinkType.PHONE in types)
        assertTrue(LinkType.USSD in types)
        assertTrue(LinkType.URL in types)
        assertTrue(LinkType.EMAIL in types)
        val url = Links.find(t).first { it.type == LinkType.URL }
        assertEquals("https://www.exemple.mg", url.value)
        assertEquals("*111#", Links.find(t).first { it.type == LinkType.USSD }.value)
    }

    @Test
    fun pasDeChevauchement() {
        val spans = Links.find("contact@site.com")
        assertEquals(1, spans.size)
        assertEquals(LinkType.EMAIL, spans.first().type)
    }
}

class DatesTest {
    private val zone = ZoneId.of("Indian/Antananarivo")
    private val now = ZonedDateTime.of(2026, 12, 1, 15, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun libellesCourts() {
        val ce_matin = ZonedDateTime.of(2026, 12, 1, 9, 5, 0, 0, zone).toInstant().toEpochMilli()
        val hier = ZonedDateTime.of(2026, 11, 30, 22, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals("09:05", Dates.short(ce_matin, now, zone, Locale.FRENCH))
        assertEquals("Hier", Dates.short(hier, now, zone, Locale.FRENCH))
    }

    @Test
    fun durees() {
        assertEquals("45 s", Dates.duration(45))
        assertEquals("3 min 12 s", Dates.duration(192))
        assertEquals("1 h 04 min", Dates.duration(3840))
        assertEquals("03:12", Dates.chrono(192))
    }
}

class VCardTest {
    @Test
    fun lectureSimple() {
        val vcf = """
            BEGIN:VCARD
            VERSION:3.0
            N:Rakoto;Jean;;;
            FN:Jean Rakoto
            TEL;TYPE=CELL:+261 34 12 345 67
            EMAIL:jean@exemple.mg
            ORG:Finday
            END:VCARD
            BEGIN:VCARD
            VERSION:2.1
            N;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:;=C3=89lodie;;;
            TEL;CELL:0331234567
            END:VCARD
        """.trimIndent()
        val e = VCard.parse(vcf)
        assertEquals(2, e.size)
        assertEquals("Jean Rakoto", e[0].name)
        assertEquals("Jean", e[0].givenName)
        assertEquals("+261 34 12 345 67", e[0].phones.first().first)
        assertEquals("Finday", e[0].organization)
        assertEquals("Élodie", e[1].name)
    }

    @Test
    fun anniversaire() {
        fun bday(valeur: String) = VCard.parse("BEGIN:VCARD\nFN:A\nBDAY$valeur\nEND:VCARD").first().birthday
        assertEquals("1990-04-15", bday(":1990-04-15"))
        assertEquals("1990-04-15", bday(":19900415"))
        assertEquals("--04-15", bday(":--04-15"))
        assertEquals("--04-15", bday(":--0415"))
        assertEquals("1990-04-15", bday(";VALUE=DATE:1990-04-15"))
        assertNull(bday(":demain"))
        assertNull(VCard.parse("BEGIN:VCARD\nFN:A\nEND:VCARD").first().birthday)
    }
}
