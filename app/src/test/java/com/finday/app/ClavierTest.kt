package com.finday.app

import com.finday.app.core.util.CurseurSaisie
import com.finday.app.core.util.UssdMenus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClavierTest {
    @Test
    fun curseurSuitLaMiseEnForme() {
        val affiche = CurseurSaisie.affichage("0341234567", "034 12 345 67")
        assertEquals("034 12 345 67", affiche)
        assertEquals(0, CurseurSaisie.versAffichage(affiche, 0))
        assertEquals(3, CurseurSaisie.versAffichage(affiche, 3))
        assertEquals(5, CurseurSaisie.versAffichage(affiche, 4))
        assertEquals(affiche.length, CurseurSaisie.versAffichage(affiche, 10))
        // Toucher juste après l'espace : même place que juste avant.
        assertEquals(3, CurseurSaisie.versBrut(affiche, 4))
        assertEquals(10, CurseurSaisie.versBrut(affiche, 99))
    }

    @Test
    fun miseEnFormeInconnueAfficheLeBrut() {
        assertEquals("#322*64#", CurseurSaisie.affichage("#322*64#", "#322*64#"))
        assertEquals("+2613", CurseurSaisie.affichage("+2613", "0 3"))
    }

    @Test
    fun insertionEtEffacementAuCurseur() {
        assertEquals("01234" to 2, CurseurSaisie.inserer("0234", 1, "1", 40))
        assertEquals("0234" to 4, CurseurSaisie.inserer("0234", 4, "9", 4))
        assertEquals("034" to 1, CurseurSaisie.effacer("0234", 2))
        assertEquals("0234" to 0, CurseurSaisie.effacer("0234", 0))
    }

    @Test
    fun offresYasAValiderParLeSysteme() {
        assertTrue(UssdMenus.parSysteme("#322*64#", emptySet()))
        assertTrue(UssdMenus.parSysteme("#322*65#", emptySet()))
        assertFalse(UssdMenus.parSysteme("#322*62#", emptySet()))
        assertTrue(UssdMenus.parSysteme("*123#", setOf("*123#")))
    }

    @Test
    fun jamaisDeCodeSecretRetenu() {
        assertTrue(UssdMenus.retenable("#322*64#"))
        assertFalse(UssdMenus.retenable("*888*123456789012345#"))
        assertFalse(UssdMenus.retenable("#111*1*0341234567#"))
        assertFalse(UssdMenus.retenable("0341234567"))
    }
}
