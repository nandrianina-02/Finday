package com.finday.app

import com.finday.app.unichat.codeDuService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Le SMS de vérification n'est lu que s'il nomme le service : un code de banque ou
 * de Mobile Money reçu au même moment ne doit jamais partir vers le serveur.
 */
class CodeDuServiceTest {

    @Test
    fun codeDuServiceNommeFinday() {
        assertEquals("482913", codeDuService("482913 est votre code de vérification Finday."))
    }

    @Test
    fun codeDuServiceNommeUniChat() {
        assertEquals("120456", codeDuService("120456 est votre code UniChat"))
        // La casse ne compte pas.
        assertEquals("120456", codeDuService("120456 est votre code UNICHAT"))
    }

    @Test
    fun codeDUneBanqueEstIgnore() {
        assertNull(codeDuService("Votre code de confirmation BOA est 556677. Ne le communiquez à personne."))
        assertNull(codeDuService("MVola : code de validation 123456"))
    }

    @Test
    fun serviceNommeSansCodeNeDonneRien() {
        assertNull(codeDuService("Bienvenue sur Finday, merci de votre inscription."))
        assertNull(codeDuService(""))
    }
}
