package com.finday.app

import com.finday.app.sync.AppelSource
import com.finday.app.sync.ConversationSource
import com.finday.app.sync.FormatBlocs
import com.finday.app.sync.MessageSource
import com.finday.app.sync.PhotoSource
import com.finday.app.sync.SimSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatBlocsTest {
    private val cle = ByteArray(32) { it.toByte() }

    @Test
    fun identifiantDeConversation() {
        // HMAC-SHA256 de « +261341234567 » sous la clé 00 01 … 1f ; le numéro local se normalise.
        assertEquals("1db77ecc448d80c6", FormatBlocs.identifiantConversation(listOf("034 12 345 67"), cle))
        // Adresses triées, jointes par une virgule, l'expéditeur alphanumérique tel quel.
        assertEquals("32d9d59c94ad14ef", FormatBlocs.identifiantConversation(listOf("Airtel", "+261341234567"), cle))
        // Ce n'est pas l'empreinte nue, que le serveur pourrait retrouver.
        assertTrue(FormatBlocs.identifiantConversation(listOf("+261341234567"), cle) != "5d3c9daad2da199c")
    }

    @Test
    fun blocsMensuelsEtIndex() {
        val maintenant = System.currentTimeMillis()
        val depuis = FormatBlocs.debutFenetre(maintenant)
        val m = MessageSource("s1", maintenant, 'r', "Bonjour", false, null)
        val blocs = FormatBlocs.blocsSms(listOf(ConversationSource(listOf("0341234567"), maintenant, "Bonjour", 1, listOf(m))), depuis, cle)
        val c = FormatBlocs.identifiantConversation(listOf("+261341234567"), cle)
        val noms = blocs.map { it.bloc }
        assertTrue("index" in noms)
        assertTrue("$c-${FormatBlocs.mois(maintenant)}" in noms)
    }

    @Test
    fun grosMoisDecoupeEnPlusieursBlocs() {
        val maintenant = System.currentTimeMillis()
        val texte = "x".repeat(10_000)
        val messages = (1..80).map { MessageSource("s$it", maintenant - it, 'e', texte, false, null) }
        val blocs = FormatBlocs.blocsSms(listOf(ConversationSource(listOf("+261341234567"), maintenant, "x", 0, messages)), FormatBlocs.debutFenetre(maintenant), cle)
        val mensuels = blocs.filter { it.bloc != "index" }
        assertTrue(mensuels.size >= 2)
        assertTrue(mensuels.all { it.json.toByteArray().size <= FormatBlocs.TAILLE_CLAIRE_MAX })
        assertTrue(mensuels.any { it.bloc.endsWith("-2") })
    }

    @Test
    fun appelsParMois() {
        val maintenant = System.currentTimeMillis()
        val blocs = FormatBlocs.blocsAppels(listOf(AppelSource("a1", "0341234567", maintenant, 64, 'r')), FormatBlocs.debutFenetre(maintenant))
        assertEquals(listOf(FormatBlocs.mois(maintenant)), blocs.map { it.bloc })
        assertTrue(blocs.single().json.contains("+261341234567"))
    }

    @Test
    fun accuseDeRemiseSeulementPourUnMessageEnvoye() {
        val maintenant = System.currentTimeMillis()
        val messages = listOf(
            MessageSource("s1", maintenant, 'e', "Bonjour", false, 1, 'r'),
            MessageSource("s2", maintenant - 1, 'e', "Salut", false, null, null),
            // Un message reçu ne porte jamais d'accusé, même si on lui en donne un par erreur.
            MessageSource("s3", maintenant - 2, 'r', "Coucou", false, null, 'r'),
        )
        val blocs = FormatBlocs.blocsSms(
            listOf(ConversationSource(listOf("+261341234567"), maintenant, "Bonjour", 0, messages)),
            FormatBlocs.debutFenetre(maintenant),
            cle,
        )
        val mensuel = blocs.single { it.bloc != "index" }.json
        assertEquals(1, Regex("\"st\":").findAll(mensuel).count())
        assertTrue(mensuel.contains("\"st\":\"r\""))
        assertTrue(mensuel.contains("\"sim\":1"))
    }

    @Test
    fun simsPubliees() {
        val bloc = FormatBlocs.blocSims(
            listOf(
                SimSource(2, "Orange", null, false),
                SimSource(1, "Telma", "034 12 345 67", true),
            ),
        )
        assertEquals("appareil", bloc.type)
        assertEquals("sim", bloc.bloc)
        // Triées par emplacement ; le numéro est normalisé, absent quand il est inconnu, « p » seulement pour la SIM par défaut.
        assertEquals(
            "{\"v\":1,\"sims\":[{\"e\":1,\"n\":\"Telma\",\"t\":\"+261341234567\",\"p\":true},{\"e\":2,\"n\":\"Orange\"}]}",
            bloc.json,
        )
    }

    @Test
    fun photosBorneesEtGroupees() {
        val petite = ByteArray(3_000) { 7 }
        val photos = (1..70).map { PhotoSource(listOf("034 00 000 %02d".format(it)), petite) } +
            // Trop lourde : laissée de côté, comme une photo sans numéro.
            PhotoSource(listOf("0341111111"), ByteArray(FormatBlocs.PHOTO_OCTETS_MAX + 1)) +
            PhotoSource(emptyList(), petite)
        val blocs = FormatBlocs.blocsPhotos(photos)
        assertEquals(listOf("0", "1", "2"), blocs.map { it.bloc })
        assertTrue(blocs.all { it.type == "photos" })
        assertTrue(blocs.all { it.json.toByteArray().size <= FormatBlocs.TAILLE_CLAIRE_MAX })
        assertTrue(blocs.first().json.contains("+261340000001"))
        assertTrue(blocs.none { it.json.contains("+261341111111") })
        // Image encodée en base64 standard.
        assertTrue(blocs.first().json.contains("\"j\":\"" + java.util.Base64.getEncoder().encodeToString(petite) + "\""))
    }

    @Test
    fun photosPlafonneesParCompte() {
        val photos = (1..FormatBlocs.PHOTOS_MAX + 50).map { PhotoSource(listOf("+26134%07d".format(it)), ByteArray(100) { 1 }) }
        val blocs = FormatBlocs.blocsPhotos(photos)
        assertEquals(FormatBlocs.PHOTOS_MAX / FormatBlocs.PHOTOS_PAR_BLOC, blocs.size)
        // Au pire : 300 photos de 6 Kio, deux fois en base64, restent très loin des 20 Mio du compte.
        val pire = FormatBlocs.PHOTOS_MAX * FormatBlocs.PHOTO_OCTETS_MAX * 4L / 3 * 4 / 3
        assertTrue(pire < 5 * 1024 * 1024)
    }

    @Test
    fun etatsDansIndexSeulementVrais() {
        val maintenant = System.currentTimeMillis()
        val depuis = FormatBlocs.debutFenetre(maintenant)
        val m = MessageSource("s1", maintenant, 'r', "Bonjour", false, null)
        val simple = FormatBlocs.blocsSms(listOf(ConversationSource(listOf("0341234567"), maintenant, "Bonjour", 0, listOf(m))), depuis, cle)
            .first { it.bloc == "index" }.json
        // Sans état particulier, l'index garde exactement son ancienne forme (même empreinte).
        for (champ in listOf("\"ep\"", "\"ar\"", "\"sp\"", "\"mu\"", "\"bl\"")) assertTrue(champ !in simple)

        val marquee = ConversationSource(
            listOf("0341234567"), maintenant, "Bonjour", 0, listOf(m),
            epingleeLe = 1234L, archivee = true, indesirable = true, sourdine = true, bloquee = true,
        )
        val index = FormatBlocs.blocsSms(listOf(marquee), depuis, cle).first { it.bloc == "index" }.json
        assertTrue("\"ep\":1234" in index)
        for (champ in listOf("ar", "sp", "mu", "bl")) assertTrue("\"$champ\":true" in index)
    }

    @Test
    fun filsFondusArchivesSeulementSiTousLeSont() {
        val maintenant = System.currentTimeMillis()
        val depuis = FormatBlocs.debutFenetre(maintenant)
        val a = ConversationSource(listOf("0341234567"), maintenant, "a", 0, emptyList(), archivee = true)
        val b = ConversationSource(listOf("+261341234567"), maintenant - 1, "b", 0, emptyList(), archivee = false)
        val index = FormatBlocs.blocsSms(listOf(a, b), depuis, cle).first { it.bloc == "index" }.json
        assertTrue("\"ar\"" !in index)
        // Le téléphone retrouve la conversation par le même identifiant que l'index.
        assertEquals(FormatBlocs.identifiantConversation(listOf("+261341234567"), cle), FormatBlocs.identifiantDe(listOf("034 12 345 67", ""), cle))
    }

    @Test
    fun blocDesCapacites() {
        val b = FormatBlocs.blocCapacites(listOf("sms", "lu"), smsParDefaut = true, telephoneParDefaut = false)
        assertEquals("appareil", b.type)
        assertEquals("capacites", b.bloc)
        assertEquals("""{"v":1,"actions":["sms","lu"],"sms":true,"telephone":false}""", b.json)
    }
}
