package com.finday.app

import com.finday.app.data.backup.BackupCodec
import com.finday.app.data.backup.BackupException
import com.finday.app.data.backup.BackupFile
import com.finday.app.data.backup.BackupInternet
import com.finday.app.data.restauration.CodeRestauration
import com.finday.app.data.restauration.DriveAppData
import com.finday.app.data.restauration.SauvegardeDistante
import com.finday.app.data.restauration.SauvegardeEnLigne
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Sauvegarde en ligne des discussions : code de restauration, chiffrement, échanges avec Drive. */
class RestaurationTest {

    // --- Code de restauration ---

    @Test
    fun alphabetSansCaracteresConfondables() {
        assertEquals(32, CodeRestauration.ALPHABET.length)
        assertEquals(32, CodeRestauration.ALPHABET.toSet().size)
        for (c in "0O1I") assertFalse("$c ne doit pas figurer", c in CodeRestauration.ALPHABET)
    }

    @Test
    fun codeGenereComplet() {
        repeat(200) {
            val code = CodeRestauration.generer()
            assertEquals(CodeRestauration.LONGUEUR, code.length)
            assertTrue(code.all { it in CodeRestauration.ALPHABET })
        }
    }

    @Test
    fun codesTousDifferents() {
        val codes = List(2000) { CodeRestauration.generer() }.toSet()
        assertEquals(2000, codes.size)
    }

    @Test
    fun affichageParGroupesDeQuatre() {
        assertEquals("ABCD-EFGH-JKLM-NPQR-STUV", CodeRestauration.afficher("ABCDEFGHJKLMNPQRSTUV"))
        val code = CodeRestauration.generer()
        assertTrue(Regex("[A-Z2-9]{4}(-[A-Z2-9]{4}){4}").matches(CodeRestauration.afficher(code)))
    }

    @Test
    fun saisieTolerante() {
        val attendu = "ABCDEFGHJKLMNPQRSTUV"
        assertEquals(attendu, CodeRestauration.normaliser("ABCD-EFGH-JKLM-NPQR-STUV"))
        assertEquals(attendu, CodeRestauration.normaliser("abcd efgh jklm npqr stuv"))
        assertEquals(attendu, CodeRestauration.normaliser("  abcd-efgh\njklm.npqr_stuv "))
        val code = CodeRestauration.generer()
        assertEquals(code, CodeRestauration.normaliser(CodeRestauration.afficher(code).lowercase()))
    }

    @Test
    fun saisieIncompleteOuFausseRefusee() {
        assertNull(CodeRestauration.normaliser(""))
        assertNull(CodeRestauration.normaliser("ABCD-EFGH-JKLM-NPQR-STU"))
        assertNull(CodeRestauration.normaliser("ABCD-EFGH-JKLM-NPQR-STUVW"))
        // 0, O, 1 et I n'existent pas dans un code : une saisie qui en contient est fausse.
        assertNull(CodeRestauration.normaliser("ABCD-EFGH-JKLM-NPQR-STU0"))
        assertNull(CodeRestauration.normaliser("ABCD-EFGH-JKLM-NPQR-STUO"))
        assertNull(CodeRestauration.normaliser("ABCD-EFGH-JKLM-NPQR-STU1"))
        assertNull(CodeRestauration.normaliser("ABCD-EFGH-JKLM-NPQR-STUI"))
    }

    @Test
    fun compteDesCaracteresUtiles() {
        assertEquals(0, CodeRestauration.caracteresUtiles("- -"))
        assertEquals(8, CodeRestauration.caracteresUtiles("abcd-efgh"))
    }

    // --- Chiffrement de la sauvegarde avec le code ---

    private fun message(id: String, texte: String): JsonObject = buildJsonObject {
        put("id", id)
        put("conversation", "c1")
        put("de", "u1")
        put("le", 1_764_000_000_000L)
        put("texte", texte)
    }

    private val fichier = BackupFile(
        createdAt = 1_764_000_000_000L,
        device = "Test",
        internet = BackupInternet("u1", listOf(message("m1", "Bonjour"), message("m2", "À demain"))),
        internetAnciens = listOf(BackupInternet("u0", listOf(message("m0", "Ancien compte")))),
    )

    @Test
    fun allerRetourAvecLeCode() {
        val code = CodeRestauration.generer()
        val octets = BackupCodec.encode(fichier, code)
        assertTrue(BackupCodec.isEncrypted(octets))
        assertEquals(fichier, BackupCodec.decode(octets, code))
    }

    @Test
    fun leTexteNApparaitPasEnClair() {
        val octets = BackupCodec.encode(fichier, CodeRestauration.generer())
        assertFalse(String(octets, Charsets.ISO_8859_1).contains("Bonjour"))
    }

    @Test
    fun mauvaisCodeReconnu() {
        val octets = BackupCodec.encode(fichier, CodeRestauration.generer())
        try {
            BackupCodec.decode(octets, CodeRestauration.generer())
            fail("un autre code ne doit pas ouvrir la sauvegarde")
        } catch (e: BackupException.WrongPassword) {
            // attendu
        }
    }

    @Test
    fun selDifferentAChaqueSauvegarde() {
        val code = CodeRestauration.generer()
        assertFalse(BackupCodec.encode(fichier, code).contentEquals(BackupCodec.encode(fichier, code)))
    }

    // --- Échanges avec Drive ---

    @Test
    fun metadonneesDeCreation() {
        val m = DriveAppData.metadonnees(42L, "Tecno Spark", 7, "inst-1", nouveau = true)
        assertEquals(DriveAppData.NOM_FICHIER, m["name"]?.jsonPrimitive?.content)
        assertEquals("appDataFolder", m["parents"].toString().trim('[', ']', '"'))
        val p = m["appProperties"]!!.jsonObject
        assertEquals("42", p["creeLe"]?.jsonPrimitive?.content)
        assertEquals("7", p["messages"]?.jsonPrimitive?.content)
        assertEquals("inst-1", p["installation"]?.jsonPrimitive?.content)
    }

    @Test
    fun metadonneesDeMiseAJourSansParent() {
        // Drive refuse « parents » dans une mise à jour.
        val m = DriveAppData.metadonnees(42L, "Tecno Spark", 7, "inst-1", nouveau = false)
        assertNull(m["parents"])
        assertNull(m["name"])
    }

    @Test
    fun appareilTronque() {
        val m = DriveAppData.metadonnees(1L, "x".repeat(200), 0, "i", nouveau = true)
        assertEquals(60, m["appProperties"]!!.jsonObject["appareil"]!!.jsonPrimitive.content.length)
    }

    @Test
    fun lectureDeLaListe() {
        val corps = """
            {"files":[
              {"id":"f2","size":"123456","appProperties":{"creeLe":"1764000000000","appareil":"Tecno Spark","messages":"512","installation":"inst-2"}},
              {"id":"f1","size":"99"}
            ]}
        """.trimIndent()
        val d = DriveAppData.lireListe(corps)
        assertNotNull(d)
        assertEquals(SauvegardeDistante("f2", 123_456L, 1_764_000_000_000L, "Tecno Spark", 512, "inst-2"), d)
    }

    @Test
    fun listeVide() {
        assertNull(DriveAppData.lireListe("""{"files":[]}"""))
        assertNull(DriveAppData.lireListe(""))
        assertNull(DriveAppData.lireListe("{}"))
    }

    @Test
    fun fichierSansProprietes() {
        val d = DriveAppData.lireListe("""{"files":[{"id":"f1"}]}""")
        assertEquals(SauvegardeDistante("f1", 0L, 0L, "", 0, ""), d)
    }

    // --- Deux téléphones avec le même code ---

    private fun distante(installation: String, creeLe: Long) = SauvegardeDistante("f", 1L, creeLe, "", 1, installation)

    @Test
    fun sauvegardeDeCeTelephoneNeBloquePas() {
        assertFalse(SauvegardeEnLigne.autreTelephonePlusRecent(distante("moi", 500L), "moi", 100L))
    }

    @Test
    fun sauvegardeRepriseNeBloquePas() {
        // Nouveau téléphone juste après restauration : il a adopté la sauvegarde de l'ancien.
        assertFalse(SauvegardeEnLigne.autreTelephonePlusRecent(distante("ancien", 500L), "nouveau", 500L))
    }

    @Test
    fun autreTelephonePlusRecentArrete() {
        // Ancien téléphone resté allumé : le nouveau a déposé une sauvegarde plus récente.
        assertTrue(SauvegardeEnLigne.autreTelephonePlusRecent(distante("nouveau", 900L), "ancien", 500L))
    }

    @Test
    fun installationInconnueNeBloquePas() {
        assertFalse(SauvegardeEnLigne.autreTelephonePlusRecent(distante("", 900L), "moi", 0L))
    }
}
