package com.finday.app

import com.finday.app.data.backup.BackupCall
import com.finday.app.data.backup.BackupCodec
import com.finday.app.data.backup.BackupException
import com.finday.app.data.backup.BackupFile
import com.finday.app.data.backup.BackupInternet
import com.finday.app.data.backup.BackupMms
import com.finday.app.data.backup.BackupMmsAddress
import com.finday.app.data.backup.BackupMmsPart
import com.finday.app.data.backup.BackupSms
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun allerRetourAvecMms() {
        val photo = java.util.Base64.getEncoder().encodeToString(ByteArray(2048) { (it % 200).toByte() })
        val mms = BackupMms(
            box = 1,
            date = 1_764_000_200_000L,
            read = false,
            subject = "Vacances",
            addresses = listOf(BackupMmsAddress("+261341234567", 137), BackupMmsAddress("+261331234567", 151)),
            parts = listOf(
                BackupMmsPart("application/smil", name = "smil.xml", text = "<smil/>", charset = 106),
                BackupMmsPart("text/plain", name = "text0.txt", text = "Regarde", charset = 106),
                BackupMmsPart("image/jpeg", name = "image0.jpg", contentId = "<image0>", data = photo),
            ),
        )
        val avecMms = fichier.copy(mms = listOf(mms))
        val relu = BackupCodec.decode(BackupCodec.encode(avecMms, "secret"), "secret")
        assertEquals(avecMms, relu)
        assertEquals(3, relu.version)
        assertEquals(mms.dedupKey("341234567"), relu.mms.first().dedupKey("341234567"))
    }

    @Test
    fun fichierVersion1SansMms() {
        // Un fichier écrit avant les MMS se relit, avec une liste de MMS vide.
        val v1 = fichier.copy(version = 1)
        val relu = BackupCodec.decode(BackupCodec.encode(v1, null), null)
        assertEquals(1, relu.version)
        assertTrue(relu.mms.isEmpty())
    }

    private fun messageInternet(id: String, texte: String, le: Long): JsonObject = buildJsonObject {
        put("id", id)
        put("conversation", "d:compte-a:compte-b")
        put("de", "compte-b")
        put("type", "texte")
        put("texte", texte)
        put("le", le)
        put("lu", true)
    }

    @Test
    fun allerRetourAvecMessagesInternet() {
        val internet = BackupInternet(
            compte = "compte-a",
            messages = listOf(messageInternet("m1", "Salama, tonga ve ?", 1_764_000_300_000L), messageInternet("m2", "Oui, à tout à l'heure", 1_764_000_360_000L)),
        )
        val avecInternet = fichier.copy(internet = internet)
        // Chiffré comme le reste : le même mot de passe protège les messages Internet.
        val octets = BackupCodec.encode(avecInternet, "secret")
        assertTrue(BackupCodec.isEncrypted(octets))
        val relu = BackupCodec.decode(octets, "secret")
        assertEquals(avecInternet, relu)
        assertEquals(listOf("m1", "m2"), relu.internet!!.messages.map { it.getValue("id").toString().trim('"') })
        assertEquals("compte-a", relu.internet!!.compte)
    }

    @Test
    fun messagesInternetIllisiblesSansMotDePasse() {
        val avecInternet = fichier.copy(internet = BackupInternet("compte-a", listOf(messageInternet("m1", "secret de famille", 1L))))
        val octets = BackupCodec.encode(avecInternet, "secret")
        // Le texte ne figure nulle part en clair dans le fichier chiffré.
        assertFalse(String(octets, Charsets.ISO_8859_1).contains("secret de famille"))
        try {
            BackupCodec.decode(octets, "autre")
            fail("mot de passe accepté à tort")
        } catch (_: BackupException.WrongPassword) {
        }
    }

    @Test
    fun fichierSansMessagesInternetSeRelit() {
        // Une sauvegarde écrite avant les messages Internet (versions 1 et 2) n'a pas ce champ.
        val ancien = BackupCodec.decode(BackupCodec.encode(fichier.copy(version = 2), null), null)
        assertNull(ancien.internet)
        assertEquals(2, ancien.version)
        assertEquals(fichier.sms, ancien.sms)
    }

    @Test
    fun champsInconnusIgnores() {
        // Une sauvegarde plus récente ajoute des champs : une version plus ancienne de Finday les ignore.
        val json = """{"version":9,"createdAt":1,"device":"Futur","nouveau":{"a":1},"internet":{"compte":"c","messages":[],"autre":true}}"""
        val relu = BackupCodec.json.decodeFromString(BackupFile.serializer(), json)
        assertEquals(9, relu.version)
        assertEquals("c", relu.internet!!.compte)
        assertTrue(relu.internet!!.messages.isEmpty())
    }
}
