package com.finday.app

import com.finday.app.core.security.Verrouillage
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verrouillage de Finday (CDC 17) : une activité recréée ou restaurée ne doit jamais l'ouvrir. */
class VerrouillageTest {

    @Test
    fun uneOuvertureOrdinaireVerrouille() {
        assertTrue(Verrouillage.aLaCreation(active = true, nouvelleActivite = true, etaitVerrouillee = false, sessionOuverte = true))
        assertFalse(Verrouillage.aLaCreation(active = false, nouvelleActivite = true, etaitVerrouillee = false, sessionOuverte = false))
    }

    @Test
    fun uneRotationPendantLeVerrouillageResteVerrouillee() {
        assertTrue(Verrouillage.aLaCreation(active = true, nouvelleActivite = false, etaitVerrouillee = true, sessionOuverte = true))
    }

    @Test
    fun uneRotationApresDeverrouillageNeReverrouillePas() {
        assertFalse(Verrouillage.aLaCreation(active = true, nouvelleActivite = false, etaitVerrouillee = false, sessionOuverte = true))
    }

    @Test
    fun unProcessusNeufVerrouilleMemeSiLActiviteEstRestauree() {
        // Finday tuée en arrière-plan puis rouverte depuis les applications récentes.
        assertTrue(Verrouillage.aLaCreation(active = true, nouvelleActivite = false, etaitVerrouillee = false, sessionOuverte = false))
    }

    @Test
    fun leRetourCompteLeDelaiChoisi() {
        assertTrue(Verrouillage.auRetour(active = true, departMs = 1_000L, maintenantMs = 32_000L, delaiSecondes = 30))
        assertFalse(Verrouillage.auRetour(active = true, departMs = 1_000L, maintenantMs = 20_000L, delaiSecondes = 30))
        assertFalse(Verrouillage.auRetour(active = false, departMs = 1_000L, maintenantMs = 99_000L, delaiSecondes = 30))
    }

    @Test
    fun sansPassageEnArrierePlanLeRetourNeVerrouillePas() {
        // Le onStart de rattrapage d'une activité recréée au premier plan.
        assertFalse(Verrouillage.auRetour(active = true, departMs = 0L, maintenantMs = 99_000_000L, delaiSecondes = 0))
    }
}
