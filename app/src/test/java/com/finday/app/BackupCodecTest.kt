package com.finday.app

import com.finday.app.data.backup.BackupCall
import com.finday.app.data.backup.BackupCodec
import com.finday.app.data.backup.BackupException
import com.finday.app.data.backup.BackupFile
import com.finday.app.data.backup.BackupSms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Scénarios du CDC 23 : sauvegarde chiffrée, mauvais mot de passe, fichier corrompu. */
class BackupCodecTest {

    private val fichier = BackupFile(
        createdAt = 1_764_000_000_000L,
        device = "Test",
        sms = listOf(BackupSms("0341234567", "Bonjour, à demain", 1_764_000_000_000L, type = 1)),
        calls = listOf(BackupCall("0331234567", 1_764_000_100_000L, 42, 2)),
        settings = mapOf("theme" to "dark"),
    )

    @Test
    fun allerRetourEnClair() {
        val octets = BackupCodec.encode(fichier, null)
        assertFalse(BackupCodec.isEncrypted(octets))
        assertEquals(fichier, BackupCodec.decode(octets, null))
    }

    @Test
    fun allerRetourChiffre() {
        val octets = BackupCodec.encode(fichier, "secret")
        assertTrue(BackupCodec.isEncrypted(octets))
        assertEquals(fichier, BackupCodec.decode(octets, "secret"))
    }

    @Test
    fun mauvaisMotDePasse() {
        val octets = BackupCodec.encode(fichier, "secret")
        try {
            BackupCodec.decode(octets, "autre")
            fail("mot de passe accepté à tort")
        } catch (_: BackupException.WrongPassword) {
        }
    }

    @Test
    fun fichierCorrompu() {
        val octets = BackupCodec.encode(fichier, null)
        val abime = octets.copyOf(octets.size / 2)
        try {
            BackupCodec.decode(abime, null)
            fail("fichier tronqué accepté")
        } catch (_: BackupException) {
        }
    }

    @Test
    fun pasUneSauvegarde() {
        try {
            BackupCodec.decode("bonjour".toByteArray(), null)
            fail("fichier étranger accepté")
        } catch (_: BackupException.NotABackup) {
        }
    }
}
