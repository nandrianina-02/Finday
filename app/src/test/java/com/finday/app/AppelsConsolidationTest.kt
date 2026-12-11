package com.finday.app

import com.finday.app.appels.DELAI_RECONNEXION_MS
import com.finday.app.appels.DecisionCollision
import com.finday.app.appels.DecisionIce
import com.finday.app.appels.DecisionRelance
import com.finday.app.appels.EtatAppel
import com.finday.app.appels.EvenementAppel
import com.finday.app.appels.IssueAppel
import com.finday.app.appels.MessageAppel
import com.finday.app.appels.PhaseAppel
import com.finday.app.appels.SignalReseau
import com.finday.app.appels.TypeSortie
import com.finday.app.appels.appelInternetPermis
import com.finday.app.appels.codeEnGroupes
import com.finday.app.appels.codeVerification
import com.finday.app.appels.decisionCollision
import com.finday.app.appels.decisionRedemarrageIce
import com.finday.app.appels.decisionRelance
import com.finday.app.appels.doitMettreEnAttente
import com.finday.app.appels.doitRelancerSonnerie
import com.finday.app.appels.doitReprendre
import com.finday.app.appels.empreinteDtls
import com.finday.app.appels.fusionnerParDate
import com.finday.app.appels.issueJournal
import com.finday.app.appels.sortieApresChangement
import com.finday.app.appels.sortieAutomatique
import com.finday.app.appels.transition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Appels Internet, lot 3 : la logique pure de la consolidation, sans téléphone ni WebRTC. */
class AppelsConsolidationTest {

    // --- Collisions ---------------------------------------------------------------------------------

    private fun collision(moi: String, autre: String, offert: String = "B", courant: String? = "A", sortant: Boolean = true, meme: Boolean = true) =
        decisionCollision(moi, autre, sortant, courant, offert, meme)

    @Test
    fun lePlusPetitIdentifiantGardeSonAppel() {
        assertEquals(DecisionCollision.GARDER_SORTANT, collision(moi = "alice", autre = "bob"))
        assertEquals(DecisionCollision.BASCULER_ENTRANT, collision(moi = "bob", autre = "alice"))
    }

    @Test
    fun lesDeuxCotesRetiennentLeMemeGagnant() {
        // Chacun applique la règle de son côté : exactement un des deux garde son appel.
        val a = collision(moi = "u1", autre = "u2")
        val b = collision(moi = "u2", autre = "u1")
        assertEquals(setOf(DecisionCollision.GARDER_SORTANT, DecisionCollision.BASCULER_ENTRANT), setOf(a, b))
    }

    @Test
    fun pasDeCollisionHorsDuCasPrecis() {
        // Appel courant pas sortant, ou déjà répondu : l'offre est traitée normalement (occupé).
        assertEquals(DecisionCollision.AUCUNE, collision("a", "b", sortant = false))
        // Autre correspondant : pas une collision, c'est une ligne occupée.
        assertEquals(DecisionCollision.AUCUNE, collision("a", "b", meme = false))
        // Même identifiant d'appel : une offre rejouée.
        assertEquals(DecisionCollision.AUCUNE, collision("a", "b", offert = "A", courant = "A"))
        // Compte inconnu : aucune règle sans identifiant.
        assertEquals(DecisionCollision.AUCUNE, decisionCollision(null, "b", true, "A", "B", true))
    }

    // --- Redémarrage ICE -----------------------------------------------------------------------------

    @Test
    fun uneLiaisonMorteRedemarre() {
        assertEquals(DecisionIce.REDEMARRER, decisionRedemarrageIce(SignalReseau.ICE_ECHEC, null, 1_000))
        assertEquals(DecisionIce.REDEMARRER, decisionRedemarrageIce(SignalReseau.RESEAU_DISPONIBLE, null, 1_000))
    }

    @Test
    fun uneLiaisonInstableOuUnReseauPerduAttend() {
        assertEquals(DecisionIce.ATTENDRE, decisionRedemarrageIce(SignalReseau.ICE_DECONNECTE, null, 1_000))
        assertEquals(DecisionIce.ATTENDRE, decisionRedemarrageIce(SignalReseau.RESEAU_PERDU, null, 1_000))
    }

    @Test
    fun sansReseauLoffreAttendSonRetour() {
        assertEquals(DecisionIce.ATTENDRE, decisionRedemarrageIce(SignalReseau.ICE_ECHEC, null, 1_000, reseauDisponible = false))
    }

    @Test
    fun apresVingtSecondesOnAbandonne() {
        val debut = 10_000L
        assertEquals(DecisionIce.REDEMARRER, decisionRedemarrageIce(SignalReseau.ICE_ECHEC, debut, debut + DELAI_RECONNEXION_MS - 1))
        assertEquals(DecisionIce.ABANDONNER, decisionRedemarrageIce(SignalReseau.ICE_ECHEC, debut, debut + DELAI_RECONNEXION_MS))
        assertEquals(DecisionIce.ABANDONNER, decisionRedemarrageIce(SignalReseau.RESEAU_PERDU, debut, debut + DELAI_RECONNEXION_MS + 5_000))
    }

    @Test
    fun laVoixRevenueNeDemandeRien() {
        assertEquals(DecisionIce.RIEN, decisionRedemarrageIce(SignalReseau.ICE_REVENU, 0L, 60_000L))
    }

    @Test
    fun offresCroiseesSurRedemarrage() {
        assertEquals(DecisionRelance.ACCEPTER, decisionRelance(sortantOrigine = true, offreLocaleEnAttente = false))
        assertEquals(DecisionRelance.ACCEPTER, decisionRelance(sortantOrigine = false, offreLocaleEnAttente = false))
        // L'appelant d'origine garde son offre ; l'appelé retire la sienne.
        assertEquals(DecisionRelance.IGNORER, decisionRelance(sortantOrigine = true, offreLocaleEnAttente = true))
        assertEquals(DecisionRelance.ANNULER_PUIS_ACCEPTER, decisionRelance(sortantOrigine = false, offreLocaleEnAttente = true))
    }

    // --- Messages : relance et nouvelles phases ---------------------------------------------------------

    @Test
    fun uneRelanceVoyageEtSeRelit() {
        val m = MessageAppel("c1", PhaseAppel.OFFRE, 5L, sdp = "v=0", relance = true)
        val relu = MessageAppel.depuisJson(m.versJson())
        assertNotNull(relu)
        assertTrue(relu!!.relance)
        assertEquals("c1", relu.appel)
    }

    @Test
    fun uneOffreOrdinaireNEstPasUneRelance() {
        val m = MessageAppel("c1", PhaseAppel.OFFRE, 5L, sdp = "v=0")
        assertFalse(MessageAppel.depuisJson(m.versJson())!!.relance)
    }

    @Test
    fun lesNouvellesPhasesSeRelisent() {
        for (p in listOf(PhaseAppel.PRIS, PhaseAppel.ATTENTE, PhaseAppel.REPRISE)) {
            val relu = MessageAppel.depuisJson(MessageAppel("c1", p, 5L).versJson())
            assertEquals(p, relu?.phase)
        }
        assertEquals("pris", PhaseAppel.PRIS.code)
        assertEquals("attente", PhaseAppel.ATTENTE.code)
        assertEquals("reprise", PhaseAppel.REPRISE.code)
    }

    // --- Code de vérification --------------------------------------------------------------------------

    private fun sdp(empreinte: String) = "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=fingerprint:sha-256 $empreinte\r\na=setup:actpass\r\n"

    private val empA = "AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89"
    private val empB = "11:22:33:44:55:66:77:88:99:00:AA:BB:CC:DD:EE:FF:11:22:33:44:55:66:77:88:99:00:AA:BB:CC:DD:EE:FF"

    @Test
    fun empreinteNormalisee() {
        assertEquals("sha-256:abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789", empreinteDtls(sdp(empA)))
        assertNull(empreinteDtls("v=0\r\n"))
        assertNull(empreinteDtls(null))
    }

    @Test
    fun codeIdentiqueDesDeuxCotes() {
        // Le téléphone appelant voit (local = A, distant = B) ; l'appelé voit l'inverse.
        val cote1 = codeVerification(sdp(empA), sdp(empB))
        val cote2 = codeVerification(sdp(empB), sdp(empA))
        assertNotNull(cote1)
        assertEquals(cote1, cote2)
        assertEquals(6, cote1!!.length)
        assertTrue(cote1.all { it.isDigit() })
    }

    @Test
    fun codeDifferentSiUneEmpreinteEstSubstituee() {
        val honnete = codeVerification(sdp(empA), sdp(empB))
        val intercepte = codeVerification(sdp(empA), sdp(empA.replace("AB", "AC")))
        assertNotEquals(honnete, intercepte)
    }

    @Test
    fun codeStableEtIndependantDuReste() {
        // Seule l'empreinte compte : le reste du SDP (candidats, identifiants ICE) change à chaque redémarrage.
        val autre = "v=0\r\na=ice-ufrag:xyz\r\n" + sdp(empA)
        assertEquals(codeVerification(sdp(empA), sdp(empB)), codeVerification(autre, sdp(empB)))
    }

    @Test
    fun codeAbsentSansEmpreinte() {
        assertNull(codeVerification(sdp(empA), "v=0\r\n"))
        assertNull(codeVerification(null, sdp(empB)))
    }

    @Test
    fun codeEnGroupesDeTrois() {
        assertEquals("123 456", codeEnGroupes("123456"))
        assertEquals("12", codeEnGroupes("12"))
    }

    // --- Sorties audio -----------------------------------------------------------------------------------

    private val telephone = setOf(TypeSortie.ECOUTEUR, TypeSortie.HAUT_PARLEUR)

    @Test
    fun sortieAutomatiqueParPriorite() {
        assertEquals(TypeSortie.ECOUTEUR, sortieAutomatique(telephone))
        assertEquals(TypeSortie.CASQUE_FILAIRE, sortieAutomatique(telephone + TypeSortie.CASQUE_FILAIRE))
        assertEquals(TypeSortie.BLUETOOTH, sortieAutomatique(telephone + TypeSortie.CASQUE_FILAIRE + TypeSortie.BLUETOOTH))
        // Tablette sans écouteur : le haut-parleur.
        assertEquals(TypeSortie.HAUT_PARLEUR, sortieAutomatique(setOf(TypeSortie.HAUT_PARLEUR)))
    }

    @Test
    fun unBluetoothQuiSeConnecteReprendLaMain() {
        val apres = telephone + TypeSortie.BLUETOOTH
        assertEquals(TypeSortie.BLUETOOTH, sortieApresChangement(telephone, apres, TypeSortie.HAUT_PARLEUR, choixManuel = true))
        assertEquals(TypeSortie.BLUETOOTH, sortieApresChangement(telephone, apres, TypeSortie.ECOUTEUR, choixManuel = false))
    }

    @Test
    fun leChoixManuelResteTantQuilEstPossible() {
        assertEquals(TypeSortie.HAUT_PARLEUR, sortieApresChangement(telephone, telephone, TypeSortie.HAUT_PARLEUR, choixManuel = true))
        val avecCasque = telephone + TypeSortie.CASQUE_FILAIRE
        assertEquals(TypeSortie.HAUT_PARLEUR, sortieApresChangement(avecCasque, avecCasque, TypeSortie.HAUT_PARLEUR, choixManuel = true))
    }

    @Test
    fun uneSortieQuiDisparaitLaisseLAutomatique() {
        val avant = telephone + TypeSortie.BLUETOOTH
        assertEquals(TypeSortie.ECOUTEUR, sortieApresChangement(avant, telephone, TypeSortie.BLUETOOTH, choixManuel = true))
    }

    @Test
    fun premiereSortieSansChoixPrecedent() {
        assertEquals(TypeSortie.CASQUE_FILAIRE, sortieApresChangement(emptySet(), telephone + TypeSortie.CASQUE_FILAIRE, null, choixManuel = false))
    }

    // --- Réglage Wi-Fi seulement ---------------------------------------------------------------------------

    @Test
    fun wifiSeulement() {
        assertTrue(appelInternetPermis(wifiSeulement = false, surWifi = false))
        assertTrue(appelInternetPermis(wifiSeulement = true, surWifi = true))
        assertFalse(appelInternetPermis(wifiSeulement = true, surWifi = false))
    }

    // --- Journal ---------------------------------------------------------------------------------------------

    @Test
    fun issuesDuJournal() {
        assertEquals(IssueAppel.MANQUE, issueJournal(EtatAppel.TERMINE, manque = true))
        assertEquals(IssueAppel.REFUSE, issueJournal(EtatAppel.REFUSE, manque = false))
        assertEquals(IssueAppel.ECHEC, issueJournal(EtatAppel.ECHEC, manque = false))
        assertEquals(IssueAppel.ECHEC, issueJournal(EtatAppel.OCCUPE, manque = false))
        assertEquals(IssueAppel.TERMINE, issueJournal(EtatAppel.TERMINE, manque = false))
        assertEquals(IssueAppel.INJOIGNABLE, issueJournal(EtatAppel.INJOIGNABLE, manque = false))
    }

    @Test
    fun injoignableSeulementAvantLaSonnerie() {
        // Aucun téléphone n'a sonné : l'appel s'arrête, injoignable.
        assertEquals(EtatAppel.INJOIGNABLE, transition(EtatAppel.SORTANT, EvenementAppel.INJOIGNABLE))
        assertTrue(EtatAppel.INJOIGNABLE.termine)
        // Le téléphone sonne déjà, ou la voix est établie : rien ne change.
        assertEquals(EtatAppel.SONNE, transition(EtatAppel.SONNE, EvenementAppel.INJOIGNABLE))
        assertEquals(EtatAppel.EN_COURS, transition(EtatAppel.EN_COURS, EvenementAppel.INJOIGNABLE))
        assertEquals(EtatAppel.ENTRANT, transition(EtatAppel.ENTRANT, EvenementAppel.INJOIGNABLE))
    }

    @Test
    fun issueInconnueDevientTerminee() {
        assertEquals(IssueAppel.TERMINE, IssueAppel.depuis("inconnue"))
        for (i in IssueAppel.entries) assertEquals(i, IssueAppel.depuis(i.code))
    }

    @Test
    fun fusionParDateDuPlusRecentAuPlusAncien() {
        val gsm = listOf(90L, 50L, 10L)
        val net = listOf(95L, 50L, 20L, 5L)
        assertEquals(listOf(95L, 90L, 50L, 50L, 20L, 10L, 5L), fusionnerParDate(gsm, net) { it })
    }

    @Test
    fun fusionAvecUneListeVide() {
        assertEquals(listOf(3L, 2L), fusionnerParDate(listOf(3L, 2L), emptyList()) { it })
        assertEquals(listOf(3L, 2L), fusionnerParDate(emptyList(), listOf(3L, 2L)) { it })
        assertEquals(emptyList<Long>(), fusionnerParDate(emptyList<Long>(), emptyList()) { it })
    }

    @Test
    fun fusionGardeLaPremiereListeEnPremierADateEgale() {
        val r = fusionnerParDate(listOf("gsm" to 10L), listOf("net" to 10L)) { it.second }
        assertEquals(listOf("gsm", "net"), r.map { it.first })
    }

    // --- Mise en attente par un appel téléphonique ---------------------------------------------------------------

    @Test
    fun miseEnAttenteEtReprise() {
        assertTrue(doitMettreEnAttente(appelGsmPresent = true, etabli = true, dejaEnAttente = false))
        assertFalse(doitMettreEnAttente(appelGsmPresent = true, etabli = true, dejaEnAttente = true))
        // Un appel qui sonne encore n'est pas mis en attente : il reste « occupé » comme avant.
        assertFalse(doitMettreEnAttente(appelGsmPresent = true, etabli = false, dejaEnAttente = false))
        assertFalse(doitMettreEnAttente(appelGsmPresent = false, etabli = true, dejaEnAttente = false))
        assertTrue(doitReprendre(appelGsmPresent = false, enAttenteLocale = true))
        assertFalse(doitReprendre(appelGsmPresent = true, enAttenteLocale = true))
        assertFalse(doitReprendre(appelGsmPresent = false, enAttenteLocale = false))
    }

    // --- Sonnerie avant Android 9 ----------------------------------------------------------------------------------

    @Test
    fun sonnerieRelanceeAvantAndroid9() {
        assertTrue(doitRelancerSonnerie(api = 26, actif = true, enLecture = false))
        assertTrue(doitRelancerSonnerie(api = 27, actif = true, enLecture = false))
        assertFalse(doitRelancerSonnerie(api = 27, actif = true, enLecture = true))
        assertFalse(doitRelancerSonnerie(api = 27, actif = false, enLecture = false))
        // Depuis l'API 28, setLooping suffit.
        assertFalse(doitRelancerSonnerie(api = 28, actif = true, enLecture = false))
    }

    // --- Machine à états : réponse sur un autre appareil --------------------------------------------------------------

    @Test
    fun repondreAilleursArreteLaSonnerie() {
        assertEquals(EtatAppel.TERMINE, com.finday.app.appels.transition(EtatAppel.ENTRANT, com.finday.app.appels.EvenementAppel.REPONDU_AILLEURS))
        // Sans effet sur un appel déjà établi ou sortant.
        assertEquals(EtatAppel.EN_COURS, com.finday.app.appels.transition(EtatAppel.EN_COURS, com.finday.app.appels.EvenementAppel.REPONDU_AILLEURS))
        assertEquals(EtatAppel.SONNE, com.finday.app.appels.transition(EtatAppel.SONNE, com.finday.app.appels.EvenementAppel.REPONDU_AILLEURS))
    }
}
