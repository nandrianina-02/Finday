package com.finday.app

import com.finday.app.unichat.Associations
import com.finday.app.unichat.AssociationContact
import com.finday.app.unichat.CompteFinday
import com.finday.app.unichat.ContactInternet
import com.finday.app.unichat.donnees.TypeRecherche
import com.finday.app.unichat.donnees.proposerRechercheEnLigne
import com.finday.app.unichat.donnees.typeRecherche
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trouver un compte sans numéro : reconnaissance de la saisie, QR code d'identifiant, association à un contact. */
class RechercheCompteTest {

    // --- Reconnaissance de la saisie -------------------------------------------------------

    @Test
    fun uneAdresseEmailEstReconnue() {
        assertEquals(TypeRecherche.EMAIL, typeRecherche("marie@exemple.com"))
        assertEquals(TypeRecherche.EMAIL, typeRecherche("  Marie.R@Exemple.MG "))
    }

    @Test
    fun unNomDUtilisateurEstReconnuAvecOuSansArobase() {
        assertEquals(TypeRecherche.PSEUDO, typeRecherche("@marie.r"))
        assertEquals(TypeRecherche.PSEUDO, typeRecherche("marie_r"))
    }

    @Test
    fun unNumeroMobileMalgacheRestePourLaDecouverteDesContacts() {
        assertEquals(TypeRecherche.TELEPHONE, typeRecherche("034 12 345 67"))
        assertFalse(proposerRechercheEnLigne("034 12 345 67"))
    }

    @Test
    fun uneSaisieIncompleteOuInvalideNEstPasUneRecherche() {
        assertNull(typeRecherche(""))
        assertNull(typeRecherche("marie@"))
        assertNull(typeRecherche("@ab"))
        assertNull(typeRecherche("@1marie"))
        assertNull(typeRecherche("marie..r"))
        assertNull(typeRecherche("12"))
        assertNull(typeRecherche("a".repeat(255)))
    }

    @Test
    fun laRechercheEnLigneEstProposeePourUnEmailOuUnNomAvecArobaseSeulement() {
        assertTrue(proposerRechercheEnLigne("marie@exemple.com"))
        assertTrue(proposerRechercheEnLigne("@marie.r"))
        // Un simple mot est le début d'un nom de contact : pas de recherche en ligne, qui coûterait une requête limitée.
        assertFalse(proposerRechercheEnLigne("marie"))
        assertFalse(proposerRechercheEnLigne("@ma"))
    }

    // --- QR code de l'identifiant -----------------------------------------------------------

    @Test
    fun leQrDUnIdentifiantSeRelitTelQuel() {
        val contenu = CompteFinday.contenuQr("@Marie.R")
        assertEquals("finday:compte:marie.r", contenu)
        assertEquals("marie.r", CompteFinday.pseudoDepuisQr(contenu!!))
    }

    @Test
    fun leQrToleraLesVariantesInoffensives() {
        assertEquals("marie.r", CompteFinday.pseudoDepuisQr("  FINDAY:COMPTE:@Marie.R \n"))
    }

    @Test
    fun unQrQuiNEstPasUnCompteFindayEstIgnore() {
        assertNull(CompteFinday.pseudoDepuisQr("BEGIN:VCARD\nVERSION:3.0\nEND:VCARD"))
        assertNull(CompteFinday.pseudoDepuisQr("finday:compte:"))
        assertNull(CompteFinday.pseudoDepuisQr("finday:compte:ab"))
        assertNull(CompteFinday.pseudoDepuisQr("finday:compte:marie@exemple.com"))
        assertNull(CompteFinday.pseudoDepuisQr("finday:compte:marie r"))
        assertNull(CompteFinday.pseudoDepuisQr("https://exemple.com/finday:compte:marie"))
    }

    @Test
    fun unNomInvalideNeDonnePasDeQr() {
        assertNull(CompteFinday.contenuQr("ab"))
        assertNull(CompteFinday.contenuQr("marie@exemple.com"))
    }

    @Test
    fun lIdentifiantAfficheAUnSeulArobase() {
        assertEquals("@marie.r", CompteFinday.affiche("marie.r"))
        assertEquals("@marie.r", CompteFinday.affiche("@marie.r"))
    }

    // --- Association à un contact -----------------------------------------------------------

    private val mobile = "034 12 345 67"
    private val autreMobile = "+261 33 98 765 43"

    @Test
    fun associerGardeLesNumerosUtilisablesEnFormeNormalisee() {
        val m = Associations.associer(emptyMap(), "u1", 7L, "Marie", listOf(mobile, "+33 6 12 34 56 78", mobile))
        assertEquals(AssociationContact(7L, "Marie", listOf("+261341234567")), m["u1"])
    }

    @Test
    fun sansNumeroUtilisableRienNEstAssocie() {
        val vide = emptyMap<String, AssociationContact>()
        assertSame(vide, Associations.associer(vide, "u1", 7L, "Marie", listOf("+33 6 12 34 56 78", "123")))
    }

    @Test
    fun unContactNePorteQuUnCompteEtUnCompteQuUnContact() {
        val a = Associations.associer(emptyMap(), "u1", 7L, "Marie", listOf(mobile))
        val b = Associations.associer(a, "u2", 7L, "Marie", listOf(mobile))
        assertEquals(setOf("u2"), b.keys)
        val c = Associations.associer(b, "u2", 9L, "Paul", listOf(autreMobile))
        assertEquals(setOf("u2"), c.keys)
        assertEquals(9L, c["u2"]?.contactId)
    }

    @Test
    fun dissocierRetireLAssociation() {
        val a = Associations.associer(emptyMap(), "u1", 7L, "Marie", listOf(mobile))
        assertTrue(Associations.dissocier(a, "u1").isEmpty())
        assertSame(a, Associations.dissocier(a, "inconnu"))
    }

    @Test
    fun lesAssociationsSurviventAUneEcritureEtUneLecture() {
        val a = Associations.associer(emptyMap(), "u1", 7L, "Marie", listOf(mobile, autreMobile))
        assertEquals(a, Associations.lire(Associations.ecrire(a)))
    }

    @Test
    fun uneLectureIllisibleDonneAucuneAssociation() {
        assertTrue(Associations.lire(null).isEmpty())
        assertTrue(Associations.lire("").isEmpty())
        assertTrue(Associations.lire("{pas du json").isEmpty())
    }

    @Test
    fun injecterRattacheLeCompteAuxNumerosDuContact() {
        val a = Associations.associer(emptyMap(), "u1", 7L, "Marie", listOf(mobile, autreMobile))
        val r = Associations.injecter(emptyMap(), a) { "Marie R." to "marie.r" }
        assertEquals(setOf("+261341234567", "+261339876543"), r.keys)
        assertEquals(ContactInternet("u1", "Marie R.", "marie.r", "+261341234567"), r["+261341234567"])
    }

    @Test
    fun injecterRepliePourLeNomDuContactQuandLeCompteEstInconnu() {
        val a = Associations.associer(emptyMap(), "u1", 7L, "Marie", listOf(mobile))
        val r = Associations.injecter(emptyMap(), a) { null to null }
        assertEquals("Marie", r["+261341234567"]?.nom)
        assertNull(r["+261341234567"]?.pseudo)
    }

    @Test
    fun uneDecouverteL_emporteSurUneAssociationPourLeMemeNumero() {
        val decouvert = ContactInternet("reel", "Vrai propriétaire", "vrai", "+261341234567")
        val a = Associations.associer(emptyMap(), "u1", 7L, "Marie", listOf(mobile))
        val r = Associations.injecter(mapOf("+261341234567" to decouvert), a) { null to null }
        assertEquals("reel", r["+261341234567"]?.utilisateurId)
    }

    @Test
    fun sansAssociationLesDecouvertesNeChangentPas() {
        val d = mapOf("+261341234567" to ContactInternet("a", "A", null, "+261341234567"))
        assertSame(d, Associations.injecter(d, emptyMap()) { null to null })
    }
}
