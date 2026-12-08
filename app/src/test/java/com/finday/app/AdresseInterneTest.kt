package com.finday.app

import com.finday.app.core.util.PhoneNumbers
import com.finday.app.unichat.AdresseInterne
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Une adresse interne ne doit jamais passer pour un numéro composable : aucun chemin SMS ne la prend. */
class AdresseInterneTest {

    @Test
    fun compteEtGroupeSeRetrouvent() {
        val compte = AdresseInterne.compte("abc-123")
        val groupe = AdresseInterne.groupe("g-456")
        assertEquals("abc-123", AdresseInterne.idCompte(compte))
        assertEquals("g-456", AdresseInterne.idGroupe(groupe))
    }

    @Test
    fun uneAdresseNEstPasConfondueAvecLAutre() {
        assertNull(AdresseInterne.idGroupe(AdresseInterne.compte("x")))
        assertNull(AdresseInterne.idCompte(AdresseInterne.groupe("x")))
    }

    @Test
    fun unNumeroOuUneAdresseVideNEstPasInterne() {
        assertNull(AdresseInterne.idCompte("+261341234567"))
        assertNull(AdresseInterne.idGroupe("0341234567"))
        assertNull(AdresseInterne.idCompte(null))
        assertNull(AdresseInterne.idGroupe(null))
        assertNull(AdresseInterne.idCompte(""))
    }

    @Test
    fun unPrefixeSansIdentifiantNEstPasUneAdresse() {
        assertNull(AdresseInterne.idCompte(PhoneNumbers.INTERNAL_ACCOUNT))
        assertNull(AdresseInterne.idGroupe(PhoneNumbers.INTERNAL_GROUP))
    }

    @Test
    fun lesAdressesInternesSontReconnuesCommeTelles() {
        assertTrue(PhoneNumbers.isInternal(AdresseInterne.compte("a")))
        assertTrue(PhoneNumbers.isInternal(AdresseInterne.groupe("a")))
        assertFalse(PhoneNumbers.isDialable(AdresseInterne.compte("a")))
        assertFalse(PhoneNumbers.isDialable(AdresseInterne.groupe("a")))
    }
}
