package com.finday.app

import com.finday.app.data.backup.BackupCodec
import com.finday.app.data.backup.BackupException
import com.finday.app.data.backup.BackupFile
import com.finday.app.data.backup.BackupInternet
import com.finday.app.data.backup.ProtectionEnLigne
import com.finday.app.data.restauration.CleSauvegarde
import com.finday.app.data.restauration.CodeCoffre
import com.finday.app.data.restauration.CodeRestauration
import com.finday.app.data.restauration.CoffreServeur
import com.finday.app.data.restauration.DriveAppData
import com.finday.app.data.restauration.IssueOuverture
import com.finday.app.data.restauration.ModeProtection
import com.finday.app.data.restauration.SauvegardeDistante
import com.finday.app.data.restauration.SauvegardeEnLigne
import com.finday.app.unichat.donnees.ErreurServeur
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/**
 * Coffre de restauration : code à 6 chiffres, clé aléatoire, fichier du
 * mode 3, choix du mode à la restauration et rétrocompatibilité avec les
 * sauvegardes faites avec le code de 20 caractères.
 */
class CoffreRestaurationTest {

    // --- Code à 6 chiffres ---

    @Test
    fun codesFacilesRefuses() {
        // Mêmes exemples que le serveur (test/coffre-finday.test.ts), qui applique la même règle.
        for (code in listOf("000000", "999999", "123456", "012345", "456789", "987654", "543210", "121212", "909090", "123123", "112233", "998877")) {
            assertTrue(code, CodeCoffre.faible(code))
        }
        for (code in listOf("482913", "730518", "100000", "135790", "246813")) {
            assertFalse(code, CodeCoffre.faible(code))
        }
    }

    @Test
    fun formatDuCode() {
        assertTrue(CodeCoffre.formatValide("482913"))
        assertFalse(CodeCoffre.formatValide("48291"))
        assertFalse(CodeCoffre.formatValide("4829130"))
        assertFalse(CodeCoffre.formatValide("48a913"))
        // Chiffres arabes-indiens : refusés, le serveur n'accepte que 0 à 9.
        assertFalse(CodeCoffre.formatValide("٤٨٢٩١٣"))
    }

    @Test
    fun doubleSaisie() {
        assertNull(CodeCoffre.verifier("482913", "482913"))
        assertEquals(CodeCoffre.Refus.DIFFERENTS, CodeCoffre.verifier("482913", "482914"))
        assertEquals(CodeCoffre.Refus.FACILE, CodeCoffre.verifier("123456", "123456"))
        assertEquals(CodeCoffre.Refus.FORMAT, CodeCoffre.verifier("4829", "4829"))
    }

    // --- Clé aléatoire ---

    @Test
    fun cleEnTexteCommeLeServeurLAttend() {
        val cle = CleSauvegarde.generer()
        assertEquals(CleSauvegarde.TAILLE, cle.size)
        val texte = CleSauvegarde.versTexte(cle)
        assertTrue(Regex("^[A-Za-z0-9_-]{43}$").matches(texte))
        assertArrayEquals(cle, CleSauvegarde.depuisTexte(texte))
        assertFalse(cle.contentEquals(CleSauvegarde.generer()))
    }

    @Test
    fun texteQuiNEstPasUneCle() {
        assertNull(CleSauvegarde.depuisTexte("trop-court"))
        assertNull(CleSauvegarde.depuisTexte("!!!"))
        assertNull(CleSauvegarde.depuisTexte(CleSauvegarde.versTexte(ByteArray(16))))
    }

    // --- Fichier chiffré par la clé (mode 3) ---

    private val fichier = BackupFile(
        createdAt = 1_764_000_000_000L,
        device = "Test",
        internet = BackupInternet(
            "u1",
            listOf(
                buildJsonObject {
                    put("id", "m1")
                    put("conversation", "c1")
                    put("de", "u1")
                    put("le", 1_764_000_000_000L)
                    put("texte", "Bonjour")
                },
            ),
        ),
    )

    @Test
    fun allerRetourAvecLaCle() {
        val cle = CleSauvegarde.generer()
        val octets = BackupCodec.encodeAvecCle(fichier, cle)
        assertTrue(BackupCodec.isEncrypted(octets))
        assertTrue(BackupCodec.protegeParCle(octets))
        assertEquals(fichier, BackupCodec.decodeAvecCle(octets, cle))
        assertFalse(String(octets, Charsets.ISO_8859_1).contains("Bonjour"))
    }

    @Test
    fun autreCleReconnue() {
        val octets = BackupCodec.encodeAvecCle(fichier, CleSauvegarde.generer())
        try {
            BackupCodec.decodeAvecCle(octets, CleSauvegarde.generer())
            fail("une autre clé ne doit pas ouvrir la sauvegarde")
        } catch (e: BackupException.WrongPassword) {
            // attendu : Block Store d'un autre compte, coffre remplacé depuis
        }
    }

    @Test
    fun enTeteModifieRefuse() {
        val cle = CleSauvegarde.generer()
        val octets = BackupCodec.encodeAvecCle(fichier, cle)
        // Nonce altéré : l'en-tête est lié au contenu, la lecture échoue sans rien rendre.
        octets[6] = (octets[6].toInt() xor 1).toByte()
        try {
            BackupCodec.decodeAvecCle(octets, cle)
            fail("un en-tête modifié ne doit pas se lire")
        } catch (e: BackupException.Corrupted) {
            // attendu
        }
    }

    @Test
    fun nonceDifferentAChaqueSauvegarde() {
        val cle = CleSauvegarde.generer()
        assertFalse(BackupCodec.encodeAvecCle(fichier, cle).contentEquals(BackupCodec.encodeAvecCle(fichier, cle)))
    }

    // --- Rétrocompatibilité : code de 20 caractères ---

    @Test
    fun ancienneSauvegardeToujoursLisible() {
        val code = CodeRestauration.generer()
        val ancienne = BackupCodec.encode(fichier, code)
        assertFalse(BackupCodec.protegeParCle(ancienne))
        assertEquals(fichier, BackupCodec.decodeEnLigne(ancienne, ProtectionEnLigne.Code(code)))
    }

    @Test
    fun lesDeuxModesNeSeConfondentPas() {
        val code = CodeRestauration.generer()
        val cle = CleSauvegarde.generer()
        val ancienne = BackupCodec.encodeEnLigne(fichier, ProtectionEnLigne.Code(code))
        val nouvelle = BackupCodec.encodeEnLigne(fichier, ProtectionEnLigne.Cle(cle))
        // Un fichier du nouveau mode ouvert avec un code : il faut la clé, pas un « mauvais code ».
        try {
            BackupCodec.decode(nouvelle, code)
            fail("un code ne doit pas ouvrir un fichier du mode 3")
        } catch (e: BackupException.CleRequise) {
            // attendu
        }
        // Un fichier de l'ancien mode ouvert avec une clé : il faut le code de 20 caractères.
        try {
            BackupCodec.decodeAvecCle(ancienne, cle)
            fail("une clé ne doit pas ouvrir un fichier de l'ancien mode")
        } catch (e: BackupException.PasswordRequired) {
            // attendu
        }
        assertEquals(fichier, BackupCodec.decodeEnLigne(nouvelle, ProtectionEnLigne.Cle(cle)))
    }

    // --- Choix du mode à la restauration ---

    private fun distante(protection: String) = SauvegardeDistante("f", 1L, 1L, "", 1, "i", protection)

    @Test
    fun modeLuDansLesProprietesDeDrive() {
        assertEquals(ModeProtection.CLE, SauvegardeEnLigne.modeRestauration(distante(DriveAppData.PROTECTION_CLE)))
        assertEquals(ModeProtection.CODE, SauvegardeEnLigne.modeRestauration(distante(DriveAppData.PROTECTION_CODE)))
        // Sauvegarde déposée par une version antérieure au coffre : aucune propriété, donc l'ancien code.
        assertEquals(ModeProtection.CODE, SauvegardeEnLigne.modeRestauration(distante("")))
    }

    @Test
    fun modeLuDansLEnTete() {
        assertEquals(ModeProtection.CLE, SauvegardeEnLigne.modeDuFichier(BackupCodec.encodeAvecCle(fichier, CleSauvegarde.generer())))
        assertEquals(ModeProtection.CODE, SauvegardeEnLigne.modeDuFichier(BackupCodec.encode(fichier, CodeRestauration.generer())))
    }

    @Test
    fun indicateurToujoursEcritDansDrive() {
        val cle = DriveAppData.metadonnees(1L, "Tecno", 3, "i", nouveau = false, protection = DriveAppData.PROTECTION_CLE)
        assertEquals("cle-v1", cle["appProperties"]!!.jsonObject["protection"]!!.jsonPrimitive.content)
        // Drive fusionne les propriétés : repasser à l'ancien mode doit écraser l'indicateur, pas le laisser.
        val code = DriveAppData.metadonnees(1L, "Tecno", 3, "i", nouveau = false)
        assertEquals("code-v1", code["appProperties"]!!.jsonObject["protection"]!!.jsonPrimitive.content)
    }

    @Test
    fun indicateurRelu() {
        val d = DriveAppData.lireListe("""{"files":[{"id":"f1","appProperties":{"creeLe":"5","protection":"cle-v1"}}]}""")
        assertEquals(DriveAppData.PROTECTION_CLE, d?.protection)
        assertEquals(ModeProtection.CLE, SauvegardeEnLigne.modeRestauration(d!!))
    }

    // --- Réponses du coffre du serveur ---

    @Test
    fun refusDuServeur() {
        assertEquals(IssueOuverture.MauvaisCode(7), CoffreServeur.issueDepuisErreur(ErreurServeur(403, "code_incorrect", "Code incorrect.", 7)))
        assertEquals(IssueOuverture.Detruit, CoffreServeur.issueDepuisErreur(ErreurServeur(403, "code_incorrect", "Code incorrect.", 0)))
        assertEquals(IssueOuverture.Detruit, CoffreServeur.issueDepuisErreur(ErreurServeur(410, "coffre_detruit", "Détruit.")))
        assertEquals(IssueOuverture.Absent, CoffreServeur.issueDepuisErreur(ErreurServeur(404, "introuvable", "Aucune clé.")))
        // Un 403 qui n'est pas un mauvais code (Origin, session) ne coûte rien et ne se présente pas comme tel.
        assertTrue(CoffreServeur.issueDepuisErreur(ErreurServeur(403, "interdit", "Refusé.")) is IssueOuverture.Echec)
        assertTrue(CoffreServeur.issueDepuisErreur(ErreurServeur(503, "coffre_indisponible", "Indisponible.")) is IssueOuverture.Echec)
        assertTrue(CoffreServeur.issueDepuisErreur(IOException("hors ligne")) is IssueOuverture.Echec)
    }
}
