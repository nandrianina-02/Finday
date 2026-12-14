package com.finday.app

import com.finday.app.data.restauration.DriveAppData
import com.finday.app.data.restauration.ErreurDrive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveErreurTest {
    @Test
    fun raisonDeLApiDesactivee() {
        val corps = """{"error":{"code":403,"message":"Google Drive API has not been used","errors":[{"message":"x","domain":"usageLimits","reason":"accessNotConfigured"}],"status":"PERMISSION_DENIED"}}"""
        val raison = DriveAppData.raisonErreur(corps)
        assertEquals("accessNotConfigured", raison)
        val e = ErreurDrive(403, raison)
        assertTrue(e.apiDesactivee)
        assertFalse(e.autorisation)
    }

    @Test
    fun raisonDansLesDetailsPuisLeStatut() {
        assertEquals("SERVICE_DISABLED", DriveAppData.raisonErreur("""{"error":{"code":403,"details":[{"reason":"SERVICE_DISABLED"}]}}"""))
        assertEquals("UNAUTHENTICATED", DriveAppData.raisonErreur("""{"error":{"code":401,"status":"UNAUTHENTICATED"}}"""))
    }

    @Test
    fun jetonRefuseEstUneAutorisation() {
        val e = ErreurDrive(401, "authError")
        assertTrue(e.autorisation)
        assertFalse(e.apiDesactivee)
        assertFalse(ErreurDrive(500).autorisation)
    }
}
