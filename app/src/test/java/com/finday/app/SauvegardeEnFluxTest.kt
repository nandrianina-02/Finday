package com.finday.app

import com.finday.app.data.backup.BackupCall
import com.finday.app.data.backup.BackupCodec
import com.finday.app.data.backup.BackupException
import com.finday.app.data.backup.BackupFile
import com.finday.app.data.backup.BackupMms
import com.finday.app.data.backup.BackupMmsAddress
import com.finday.app.data.backup.BackupMmsPart
import com.finday.app.data.backup.BackupSms
import com.finday.app.data.backup.ChiffrementSegments
import com.finday.app.data.backup.EcrivainSauvegarde
import com.finday.app.data.backup.EntreeSegments
import com.finday.app.data.backup.MmsAEcrire
import com.finday.app.data.backup.SortieSegments
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Base64
import java.util.zip.GZIPInputStream
import kotlin.random.Random

/**
 * Sauvegarde écrite et relue en flux (CDC 16.1) : même contenu qu'avant, médias
 * jamais tenus en entier, chiffrement par segments résistant à la troncature.
 */
class SauvegardeEnFluxTest {

    private val photo = Random(7).nextBytes(150_000)

    private val texte = BackupMmsPart(contentType = "text/plain", charset = 106, text = "Regarde")
    private val image = BackupMmsPart(contentType = "image/jpeg", name = "photo.jpg")
    private val mms = BackupMms(
        box = 1,
        date = 1_764_000_200_000L,
        subject = "Photo",
        addresses = listOf(BackupMmsAddress("0341234567", 137)),
        parts = listOf(texte, image),
    )
    private val sms = BackupSms("0341234567", "Bonjour, à demain", 1_764_000_000_000L, type = 1)
    private val appel = BackupCall("0331234567", 1_764_000_100_000L, 42, 2)

    /** Ce que le flux doit produire, exprimé avec le modèle complet. */
    private val attendu = BackupFile(
        createdAt = 1_764_000_000_000L,
        device = "Test",
        sms = listOf(sms),
        calls = listOf(appel),
        mms = listOf(mms.copy(parts = listOf(texte, image.copy(data = Base64.getEncoder().encodeToString(photo))))),
    )

    private fun ecrire(password: String?, mediaIllisible: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        BackupCodec.ouvrirEcriture(out, password).use { flux ->
            val e = EcrivainSauvegarde(flux)
            e.entete(attendu.createdAt, attendu.device)
            e.liste("sms", BackupSms.serializer()) { emettre -> emettre(sms) }
            e.listeMms { emettre ->
                val media: () -> java.io.InputStream? = if (mediaIllisible) ({ null }) else ({ ByteArrayInputStream(photo) })
                emettre(MmsAEcrire(mms, listOf(null, media)))
            }
            e.liste("calls", BackupCall.serializer()) { emettre -> emettre(appel) }
            e.terminer()
        }
        return out.toByteArray()
    }

    @Test
    fun allerRetourEnClair() {
        val octets = ecrire(null)
        assertFalse(BackupCodec.isEncrypted(octets))
        assertEquals(attendu, BackupCodec.decode(octets, null))
    }

    @Test
    fun allerRetourChiffreParSegments() {
        val octets = ecrire("secret")
        assertTrue(BackupCodec.isEncrypted(octets))
        assertEquals(attendu, BackupCodec.decode(octets, "secret"))
    }

    @Test
    fun mauvaisMotDePasseEtMotDePasseManquant() {
        val octets = ecrire("secret")
        try {
            BackupCodec.decode(octets, "autre")
            fail("mot de passe accepté à tort")
        } catch (_: BackupException.WrongPassword) {
        }
        try {
            BackupCodec.decode(octets, null)
            fail("lu sans mot de passe")
        } catch (_: BackupException.PasswordRequired) {
        }
    }

    @Test
    fun fichierChiffreTronque() {
        val octets = ecrire("secret")
        for (taille in listOf(octets.size - 1, octets.size - 20, octets.size / 2, 70)) {
            try {
                BackupCodec.decode(octets.copyOf(taille), "secret")
                fail("fichier tronqué à $taille accepté")
            } catch (_: BackupException.Corrupted) {
            }
        }
    }

    /** Les versions précédentes de Finday relisent le JSON avec le sérialiseur généré. */
    @Test
    fun jsonLisibleParLeSerialiseurGenere() {
        val octets = ecrire(null)
        val texteJson = GZIPInputStream(ByteArrayInputStream(octets, 5, octets.size - 5)).use { it.readBytes() }.toString(Charsets.UTF_8)
        assertEquals(attendu, BackupCodec.json.decodeFromString(BackupFile.serializer(), texteJson))
    }

    @Test
    fun mediaIllisibleGardeLaPieceSansDonnees() {
        val relu = BackupCodec.decode(ecrire(null, mediaIllisible = true), null)
        assertEquals(listOf(texte, image), relu.mms.single().parts)
    }

    @Test
    fun mmsRemisUnParUn() {
        val recus = mutableListOf<BackupMms>()
        val f = BackupCodec.lire(ByteArrayInputStream(ecrire("secret")), "secret") { recus += it }
        assertTrue(f.mms.isEmpty())
        assertEquals(attendu.mms, recus)
        assertEquals(attendu.sms, f.sms)
        assertEquals(attendu.calls, f.calls)
    }

    @Test
    fun erreurDuDestinataireRemonteTelleQuelle() {
        val erreur = IllegalStateException("rangement impossible")
        try {
            BackupCodec.lire(ByteArrayInputStream(ecrire(null)), null) { throw erreur }
            fail("erreur avalée")
        } catch (e: IllegalStateException) {
            assertSame(erreur, e)
        }
    }

    /** L'ancien format d'un seul tenant (mode 1) reste lu par le nouveau lecteur. */
    @Test
    fun ancienModeChiffreToujoursLu() {
        val octets = BackupCodec.encode(attendu, "secret")
        assertEquals(attendu, BackupCodec.lire(ByteArrayInputStream(octets), "secret"))
    }

    // --- Segments ---

    private val cle = ByteArray(32) { it.toByte() }
    private val prefixe = ByteArray(ChiffrementSegments.PREFIXE) { (it * 3).toByte() }
    private val aad = "entete".toByteArray()

    private fun chiffrer(clair: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        SortieSegments(out, cle, prefixe, aad).use { it.write(clair) }
        return out.toByteArray()
    }

    private fun dechiffrer(chiffre: ByteArray): ByteArray =
        EntreeSegments(ByteArrayInputStream(chiffre), cle, prefixe, aad).use { it.readBytes() }

    /** Découpe le flux chiffré en segments (drapeau, longueur, chiffré). */
    private fun segments(chiffre: ByteArray): List<ByteArray> {
        val b = ByteBuffer.wrap(chiffre)
        val liste = mutableListOf<ByteArray>()
        while (b.hasRemaining()) {
            val debut = b.position()
            b.get()
            val n = b.int
            b.position(b.position() + n)
            liste += chiffre.copyOfRange(debut, b.position())
        }
        return liste
    }

    @Test
    fun segmentsAllerRetourAuxLimites() {
        val t = ChiffrementSegments.TAILLE
        for (taille in listOf(0, 1, t - 1, t, t + 1, 3 * t, 3 * t + 17)) {
            val clair = Random(taille).nextBytes(taille)
            assertArrayEquals("taille $taille", clair, dechiffrer(chiffrer(clair)))
        }
    }

    @Test
    fun segmentsRetireOuDeplaceRefuse() {
        val parts = segments(chiffrer(Random(1).nextBytes(3 * ChiffrementSegments.TAILLE + 5)))
        assertEquals(4, parts.size)
        val sansLeDeuxieme = (parts.take(1) + parts.drop(2)).reduce { a, b -> a + b }
        val sansLeDernier = parts.dropLast(1).reduce { a, b -> a + b }
        val inverses = (listOf(parts[1], parts[0]) + parts.drop(2)).reduce { a, b -> a + b }
        for (abime in listOf(sansLeDeuxieme, sansLeDernier, inverses)) {
            try {
                dechiffrer(abime)
                fail("flux abîmé accepté")
            } catch (_: BackupException.Corrupted) {
            }
        }
    }

    @Test
    fun drapeauDernierFalsifieRefuse() {
        val parts = segments(chiffrer(Random(2).nextBytes(2 * ChiffrementSegments.TAILLE + 5)))
        // Le premier segment se prétend le dernier : le fichier semblerait complet.
        val premier = parts[0].copyOf().also { it[0] = 1 }
        try {
            dechiffrer(premier)
            fail("drapeau falsifié accepté")
        } catch (_: BackupException.Corrupted) {
        }
    }
}
