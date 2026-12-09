package com.finday.app

import com.finday.app.unichat.ArchivesLogique
import com.finday.app.unichat.CompteConnu
import com.finday.app.unichat.ConversationGroupe
import com.finday.app.unichat.ConversationInternet
import com.finday.app.unichat.ModeEcritureInternet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Discussions gardées d'un compte déconnecté : liste des comptes connus, fusion en lecture seule, zone d'écriture. */
class ArchivesLogiqueTest {

    private fun conv(
        id: String,
        date: Long,
        texte: String = "t$date",
        nonLus: Int = 0,
        epinglee: Boolean = false,
        nom: String = "",
    ) = ConversationInternet(
        utilisateurId = id, nom = nom, dernierTexte = texte, date = date, nonLus = nonLus,
        dernierSortant = false, epinglee = epinglee,
    )

    @Test
    fun fichierDeBaseDonneLIdentifiantDuCompte() {
        assertEquals("abc-123", ArchivesLogique.idDepuisFichier("unichat-abc-123.db"))
        assertNull(ArchivesLogique.idDepuisFichier("unichat-abc-123.db-journal"))
        assertNull(ArchivesLogique.idDepuisFichier("unichat-.db"))
        assertNull(ArchivesLogique.idDepuisFichier("autre.db"))
    }

    @Test
    fun listeDesComptesSeRelitTelleQuelleEtResisteAuTexteAbime() {
        val liste = listOf(CompteConnu("a", "Alice", "+261341234567"), CompteConnu("b"))
        assertEquals(liste, ArchivesLogique.decoder(ArchivesLogique.encoder(liste)))
        assertTrue(ArchivesLogique.decoder(null).isEmpty())
        assertTrue(ArchivesLogique.decoder("pas du json").isEmpty())
    }

    @Test
    fun retenirMetEnTeteSansPerdreNomNiNumero() {
        val avant = listOf(CompteConnu("a", "Alice", "+261341234567"), CompteConnu("b", "Bob"))
        val apres = ArchivesLogique.retenir(avant, CompteConnu("b", "", "+261331234567"))
        assertEquals(listOf("b", "a"), apres.map { it.id })
        assertEquals(CompteConnu("b", "Bob", "+261331234567"), apres.first())
        assertEquals(2, apres.size)
    }

    @Test
    fun oublierRetireLeCompte() {
        val liste = listOf(CompteConnu("a"), CompteConnu("b"))
        assertEquals(listOf("b"), ArchivesLogique.oublier(liste, "a").map { it.id })
    }

    @Test
    fun anciensComptesSontCeuxDontLaBaseExisteSaufLeCompteOuvert() {
        val connus = listOf(CompteConnu("a", "Alice"), CompteConnu("b", "Bob"), CompteConnu("c", "Chloe"))
        // c n'a plus de base (effacée) ; d existe sans figurer dans la liste (compte d'avant cette version).
        val anciens = ArchivesLogique.anciens(connus, listOf("a", "b", "d"), ouvert = "a")
        assertEquals(listOf("b", "d"), anciens.map { it.id })
        assertEquals("Bob", anciens.first().nom)
        // Aucun compte ouvert : tous se lisent.
        assertEquals(listOf("a", "b", "d"), ArchivesLogique.anciens(connus, listOf("a", "b", "d"), ouvert = null).map { it.id })
    }

    @Test
    fun sansArchivesLaListeVivanteResteIntacte() {
        val vivantes = listOf(conv("p", 10))
        assertEquals(vivantes, ArchivesLogique.fusionnerDirectes(vivantes, emptyList()))
    }

    @Test
    fun correspondantJointSeulementParUnAncienCompteResteVisibleSansNonLuNiEpingle() {
        val archivees = listOf(conv("p", 50, nonLus = 4, epinglee = true, nom = "Paul"))
        val fusion = ArchivesLogique.fusionnerDirectes(emptyList(), archivees)
        assertEquals(1, fusion.size)
        assertEquals("Paul", fusion.first().nom)
        assertEquals(0, fusion.first().nonLus)
        assertFalse(fusion.first().epinglee)
    }

    @Test
    fun memeCorrespondantUneSeuleDiscussionEtLeCompteOuvertGardeSesReglages() {
        val vivantes = listOf(conv("p", 100, nonLus = 2, epinglee = true))
        val archivees = listOf(conv("p", 300, texte = "ancien plus recent", nonLus = 9, nom = "Paul"))
        val fusion = ArchivesLogique.fusionnerDirectes(vivantes, archivees)
        assertEquals(1, fusion.size)
        with(fusion.first()) {
            assertEquals("ancien plus recent", dernierTexte)
            assertEquals(300L, date)
            assertEquals(2, nonLus)
            assertTrue(epinglee)
            assertEquals("Paul", nom)
        }
        // Une archive plus ancienne ne change pas l'aperçu.
        val moinsRecente = ArchivesLogique.fusionnerDirectes(vivantes, listOf(conv("p", 50)))
        assertEquals(100L, moinsRecente.first().date)
    }

    @Test
    fun deuxAnciensComptesPourLeMemeCorrespondantDonnentLePlusRecent() {
        val fusion = ArchivesLogique.fusionnerDirectes(emptyList(), listOf(conv("p", 10), conv("p", 30), conv("q", 20)))
        assertEquals(2, fusion.size)
        assertEquals(30L, fusion.first { it.utilisateurId == "p" }.date)
    }

    @Test
    fun groupesAnciensAjoutesSansDoublonEtSansReglages() {
        val vivant = ConversationGroupe("g1", "Famille", "salut", 100, 3, epinglee = true)
        val ancien = ConversationGroupe("g2", "Travail", "bonjour", 50, 7, epinglee = true, muette = true)
        val doublon = ConversationGroupe("g1", "Famille (ancien)", "vieux", 10, 1)
        val fusion = ArchivesLogique.fusionnerGroupes(listOf(vivant), listOf(ancien, doublon))
        assertEquals(listOf("g1", "g2"), fusion.map { it.id })
        assertEquals("Famille", fusion[0].nom)
        assertEquals(0, fusion[1].nonLus)
        assertFalse(fusion[1].epinglee)
        assertFalse(fusion[1].muette)
    }

    @Test
    fun zoneDEcritureSansArchiveNeChangeRien() {
        assertEquals(
            ModeEcritureInternet.LIBRE,
            ArchivesLogique.modeEcriture(groupe = true, sansNumero = false, compteConnecte = false, groupeVivant = false, aDesArchives = false),
        )
    }

    @Test
    fun groupeDUnAncienCompteSeLitSeulement() {
        assertEquals(
            ModeEcritureInternet.LECTURE_SEULE,
            ArchivesLogique.modeEcriture(groupe = true, sansNumero = false, compteConnecte = true, groupeVivant = false, aDesArchives = true),
        )
        assertEquals(
            ModeEcritureInternet.LIBRE,
            ArchivesLogique.modeEcriture(groupe = true, sansNumero = false, compteConnecte = true, groupeVivant = true, aDesArchives = true),
        )
    }

    @Test
    fun correspondantSansNumeroSeLitSeulementQuandAucunCompteNEstConnecte() {
        assertEquals(
            ModeEcritureInternet.LECTURE_SEULE,
            ArchivesLogique.modeEcriture(groupe = false, sansNumero = true, compteConnecte = false, groupeVivant = false, aDesArchives = true),
        )
        assertEquals(
            ModeEcritureInternet.LIBRE,
            ArchivesLogique.modeEcriture(groupe = false, sansNumero = true, compteConnecte = true, groupeVivant = false, aDesArchives = true),
        )
    }

    @Test
    fun correspondantAvecNumeroGardeLesSmsEtAfficheUnAvis() {
        assertEquals(
            ModeEcritureInternet.AVIS,
            ArchivesLogique.modeEcriture(groupe = false, sansNumero = false, compteConnecte = false, groupeVivant = false, aDesArchives = true),
        )
        assertEquals(
            ModeEcritureInternet.LIBRE,
            ArchivesLogique.modeEcriture(groupe = false, sansNumero = false, compteConnecte = true, groupeVivant = false, aDesArchives = true),
        )
    }

    @Test
    fun libelleDuCompteSeRabatSurLeNumero() {
        assertEquals("Alice", ArchivesLogique.libelle(CompteConnu("a", "Alice", "+261341234567")))
        assertEquals("+261341234567", ArchivesLogique.libelle(CompteConnu("a", "", "+261341234567")))
        assertEquals("", ArchivesLogique.libelle(CompteConnu("a")))
    }
}
