package com.finday.app

import com.finday.app.core.db.Enregistrement
import com.finday.app.core.enregistrement.ModeAuto
import com.finday.app.core.enregistrement.TypeEnregistrement
import com.finday.app.core.enregistrement.doitEnregistrerAuto
import com.finday.app.core.enregistrement.emplacementEstDocument
import com.finday.app.core.enregistrement.enregistrementExploitable
import com.finday.app.core.enregistrement.filtrerEnregistrements
import com.finday.app.core.enregistrement.nomFichierEnregistrement
import com.finday.app.core.enregistrement.typeInternet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class EnregistrementLogiqueTest {

    @Test
    fun modeAutoParDefautDesactive() {
        assertEquals(ModeAuto.NON, ModeAuto.de(null))
        assertEquals(ModeAuto.NON, ModeAuto.de("n'importe quoi"))
        assertEquals(ModeAuto.CONTACTS, ModeAuto.de("contacts"))
        assertEquals(ModeAuto.INCONNUS, ModeAuto.de(ModeAuto.INCONNUS.cle))
    }

    @Test
    fun choixAutomatiqueSelonLeCorrespondant() {
        for (connu in listOf(true, false)) {
            assertFalse(doitEnregistrerAuto(ModeAuto.NON, connu))
            assertTrue(doitEnregistrerAuto(ModeAuto.TOUS, connu))
        }
        assertTrue(doitEnregistrerAuto(ModeAuto.CONTACTS, true))
        assertFalse(doitEnregistrerAuto(ModeAuto.CONTACTS, false))
        assertFalse(doitEnregistrerAuto(ModeAuto.INCONNUS, true))
        assertTrue(doitEnregistrerAuto(ModeAuto.INCONNUS, false))
    }

    @Test
    fun nomDeFichierSansDonneePersonnelle() {
        // 9 décembre 2026, 14:25:30 UTC.
        val debut = java.time.ZonedDateTime.of(2026, 12, 9, 14, 25, 30, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        assertEquals("Finday_20261209_142530.m4a", nomFichierEnregistrement(debut, ZoneId.of("UTC")))
    }

    @Test
    fun emplacementDocumentOuChemin() {
        assertTrue(emplacementEstDocument("content://com.android.externalstorage.documents/tree/primary%3AAppels/document/x"))
        assertFalse(emplacementEstDocument("/storage/emulated/0/Android/data/com.finday.app/files/Enregistrements/a.m4a"))
    }

    @Test
    fun fauxDepartsEcartes() {
        assertFalse(enregistrementExploitable(0, 30))
        assertFalse(enregistrementExploitable(500, 30))
        assertFalse(enregistrementExploitable(50_000, 0))
        assertTrue(enregistrementExploitable(50_000, 12))
    }

    @Test
    fun typeInternetDitLesVoixCaptees() {
        assertEquals(TypeEnregistrement.INTERNET_DEUX_VOIX, typeInternet(microCapte = true, recuCapte = true))
        assertEquals(TypeEnregistrement.INTERNET_PARTIEL, typeInternet(microCapte = true, recuCapte = false))
        assertEquals(TypeEnregistrement.INTERNET_PARTIEL, typeInternet(microCapte = false, recuCapte = true))
        assertTrue(TypeEnregistrement.INTERNET_PARTIEL.internet)
        assertFalse(TypeEnregistrement.GSM_MICRO.internet)
        assertEquals(TypeEnregistrement.GSM_MICRO, TypeEnregistrement.de("inconnu"))
    }

    private fun ligne(nom: String, numero: String) = Enregistrement(
        nom = nom, numero = numero, type = "gsm_micro", sortant = false,
        debut = 0L, dureeSecondes = 10L, taille = 5_000L, emplacement = "/x",
    )

    @Test
    fun rechercheParNomOuNumero() {
        val liste = listOf(
            ligne("Hery Rakoto", "+261341234567"),
            ligne("Mialy", "0331122334"),
            ligne("Numéro masqué", ""),
        )
        assertEquals(3, filtrerEnregistrements(liste, "  ").size)
        assertEquals(listOf("Hery Rakoto"), filtrerEnregistrements(liste, "hery").map { it.nom })
        assertEquals(listOf("Mialy"), filtrerEnregistrements(liste, "mial").map { it.nom })
        // Le numéro se cherche sur les chiffres, quelle que soit la mise en forme.
        assertEquals(listOf("Hery Rakoto"), filtrerEnregistrements(liste, "34 12").map { it.nom })
        assertEquals(listOf("Mialy"), filtrerEnregistrements(liste, "033 11").map { it.nom })
        assertTrue(filtrerEnregistrements(liste, "zzz").isEmpty())
        // Un seul chiffre est trop vague pour chercher dans les numéros.
        assertTrue(filtrerEnregistrements(liste, "9").isEmpty())
    }
}
