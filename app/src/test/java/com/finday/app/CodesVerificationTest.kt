package com.finday.app

import com.finday.app.core.ui.normaliserCode
import com.finday.app.unichat.CodesVerification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Le code de vérification est pris à la réception du SMS, sans attendre que le
 * message soit ouvert ; il ne doit partir qu'une fois vers le serveur, et
 * jamais s'il vient d'un autre expéditeur que le service.
 */
class CodesVerificationTest {

    @Before
    fun avant() {
        CodesVerification.oublier()
    }

    @Test
    fun leTexteDuServeurDonneLeCode() {
        val corps = "482913 est votre code UniChat. Il expire dans 10 minutes. Ne le communiquez à personne."
        assertEquals("482913", CodesVerification.signaler(corps, maintenant = 1_000L))
        assertEquals("482913", CodesVerification.dernier.value?.code)
        assertEquals(1_000L, CodesVerification.dernier.value?.recuLe)
        assertFalse(CodesVerification.dernier.value!!.manuel)
    }

    @Test
    fun unCodeDeBanqueNEstPasRetenu() {
        assertNull(CodesVerification.signaler("MVola : code de validation 123456", maintenant = 1_000L))
        assertNull(CodesVerification.signaler("Votre code BOA est 556677. Ne le communiquez à personne."))
        assertNull(CodesVerification.dernier.value)
    }

    @Test
    fun unCodeNeSeVerifieQuUneFois() {
        assertTrue(CodesVerification.consommer("482913"))
        assertFalse(CodesVerification.consommer("482913"))
        assertTrue(CodesVerification.consommer("120456"))
    }

    @Test
    fun unCodeAnterieurALaDemandeEstIgnore() {
        CodesVerification.signaler("482913 est votre code UniChat.", maintenant = 1_000L)
        assertNull(CodesVerification.aPrendre(CodesVerification.dernier.value, depuis = 2_000L))
        assertEquals("482913", CodesVerification.aPrendre(CodesVerification.dernier.value, depuis = 500L))
        // Déjà pris : la vérification en arrière-plan ne le renvoie pas.
        assertNull(CodesVerification.aPrendre(CodesVerification.dernier.value, depuis = 500L))
    }

    @Test
    fun uneSaisieSeRepresenteApresUnRefus() {
        CodesVerification.saisir("482913", maintenant = 1_000L)
        assertEquals("482913", CodesVerification.aPrendre(CodesVerification.dernier.value, depuis = 500L))
        assertEquals("482913", CodesVerification.aPrendre(CodesVerification.dernier.value, depuis = 500L))
    }

    @Test
    fun lesCodesAnciensSontOublies() {
        repeat(9) { i -> assertTrue(CodesVerification.consommer("10000$i")) }
        // Le plus ancien est sorti de la liste bornée.
        assertTrue(CodesVerification.consommer("100000"))
        assertFalse(CodesVerification.consommer("100008"))
    }

    @Test
    fun lEcranVisibleSeCompte() {
        assertFalse(CodesVerification.ecranVisible)
        CodesVerification.ecranAffiche()
        assertTrue(CodesVerification.ecranVisible)
        CodesVerification.ecranMasque()
        assertFalse(CodesVerification.ecranVisible)
        CodesVerification.ecranMasque()
        assertFalse(CodesVerification.ecranVisible)
    }

    @Test
    fun leCollageNeGardeQueSixChiffres() {
        assertEquals("482913", normaliserCode("482 913"))
        assertEquals("482913", normaliserCode("Code : 482-913"))
        assertEquals("482913", normaliserCode("4829137"))
        assertEquals("48", normaliserCode("48"))
        assertEquals("", normaliserCode("abc"))
    }
}
