package com.finday.app

import com.finday.app.core.db.FindayDatabase
import com.finday.app.core.db.MIGRATION_6_7
import com.finday.app.core.db.SQL_EFFACER_REPONSES_RECHARGE
import com.finday.app.data.recharge.IssueRecharge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Réponses rapides traduites (CDC 15) et historique des recharges sans le texte
 * des réponses USSD (CDC 17).
 */
class DonneesReponsesTest {

    @Test
    fun migrationSixSeptSansChangementDeSchema() {
        assertEquals(6, MIGRATION_6_7.startVersion)
        assertEquals(7, MIGRATION_6_7.endVersion)
        // Une mise à jour des données seulement : Room vérifie le schéma, qui doit rester celui de la version 6.
        assertTrue(SQL_EFFACER_REPONSES_RECHARGE.startsWith("UPDATE `recharge`"))
        for (mot in listOf("ALTER", "CREATE", "DROP")) assertFalse(SQL_EFFACER_REPONSES_RECHARGE.contains(mot))
        assertTrue(SQL_EFFACER_REPONSES_RECHARGE.contains("'${IssueRecharge.RECUE}'"))
    }

    @Test
    fun issueSansLeTexte() {
        assertNull(IssueRecharge.classer(null))
        assertNull(IssueRecharge.classer("  "))
        assertEquals(IssueRecharge.REUSSIE, IssueRecharge.classer("Votre recharge de 2000 Ar a été effectuée avec succès."))
        assertEquals(IssueRecharge.REUSSIE, IssueRecharge.classer("Recharge successful. New balance: 3500 Ar"))
        assertEquals(IssueRecharge.REFUSEE, IssueRecharge.classer("Le code 12345678901234 est invalide."))
        assertEquals(IssueRecharge.REFUSEE, IssueRecharge.classer("Code déjà utilisé. Votre solde est de 120 Ar"))
        assertEquals(IssueRecharge.RECUE, IssueRecharge.classer("Bienvenue sur Yas"))
    }

    @Test
    fun ancienTexteJamaisAffiche() {
        assertEquals(IssueRecharge.RECUE, IssueRecharge.normaliser("Votre solde est de 120 Ar, code 1234"))
        assertEquals(IssueRecharge.REUSSIE, IssueRecharge.normaliser(IssueRecharge.REUSSIE))
        assertNull(IssueRecharge.normaliser(null))
    }

    @Test
    fun neufReponsesParDefaut() {
        val genres = FindayDatabase.REPONSES_PAR_DEFAUT.map { it.first }
        assertEquals(listOf("reply", "reply", "reply", "reply", "template", "template", "reject", "reject", "reject"), genres)
        assertEquals(9, FindayDatabase.REPONSES_PAR_DEFAUT.map { it.second }.toSet().size)
    }

    /** Mêmes clés en français, anglais et malgache : une traduction manquante retomberait en français. */
    @Test
    fun textesDansLesTroisLangues() {
        fun cles(dossier: String): Set<String> {
            val f = listOf("src/main/res/$dossier/strings_donnees.xml", "app/src/main/res/$dossier/strings_donnees.xml")
                .map(::File).first { it.exists() }
            return Regex("""<string name="([^"]+)"""").findAll(f.readText()).map { it.groupValues[1] }.toSet()
        }
        val fr = cles("values")
        assertEquals(12, fr.size)
        assertEquals(fr, cles("values-en"))
        assertEquals(fr, cles("values-mg"))
    }
}
