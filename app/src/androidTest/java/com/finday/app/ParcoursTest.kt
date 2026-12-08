package com.finday.app

import android.content.Intent
import android.os.ParcelFileDescriptor
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertNotEquals
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Parcours clés de Finday sur émulateur : l'application doit démarrer et
 * ses écrans principaux s'ouvrir sans plantage avant toute publication.
 *
 * Dans un émulateur, Finday n'est ni l'application SMS ni l'application
 * Téléphone par défaut (CDC 16) : les écrans doivent s'afficher quand même,
 * donc aucun test ne suppose un rôle ni le réseau.
 *
 * Les libellés viennent des ressources de l'application (langue de
 * l'émulateur) plutôt que de textes écrits en dur : une retouche de texte
 * ne casse pas les tests. Aucun testTag n'a été nécessaire.
 */
@RunWith(AndroidJUnit4::class)
class ParcoursTest {

    // Règle sans activité : l'état de l'accueil doit être fixé AVANT le lancement.
    @get:Rule
    val compose = createEmptyComposeRule()

    private val cible = InstrumentationRegistry.getInstrumentation().targetContext
    private var scenario: ActivityScenario<MainActivity>? = null

    @After
    fun fermer() {
        scenario?.close()
    }

    @Test
    fun demarrageSansPlantage() {
        lancer(accueilFait = true)
        attendreOnglets()
        assertNotEquals(androidx.lifecycle.Lifecycle.State.DESTROYED, scenario!!.state)
    }

    @Test
    fun accueilParcouruJusquAuBout() {
        lancer(accueilFait = false)
        attendreTexte(R.string.onb_welcome_title)

        compose.onNode(hasText(texte(R.string.onb_start))).performClick()
        attendreTexte(R.string.onb_sms_title)

        compose.onNode(hasText(texte(R.string.onb_later))).performClick()
        attendreTexte(R.string.onb_dialer_title)

        // Autorisations, messagerie Internet, fiabilité : trois étapes encore,
        // la dernière n'ayant plus de « Plus tard » mais « Terminer ».
        repeat(3) { compose.onNode(hasText(texte(R.string.onb_later))).performClick() }
        attendreTexte(R.string.onb_finish)
        compose.onNode(hasText(texte(R.string.onb_finish))).performClick()

        attendreOnglets()
    }

    @Test
    fun ongletsOuverts() {
        lancer(accueilFait = true)
        attendreOnglets()
        listOf(R.string.nav_calls, R.string.nav_contacts, R.string.nav_settings, R.string.nav_messages).forEach {
            onglet(it).performClick()
            onglet(it).assertIsSelected()
        }
    }

    @Test
    fun messagerieInternetDeconnectee() {
        lancer(accueilFait = true)
        attendreOnglets()
        onglet(R.string.nav_settings).performClick()
        ouvrirReglage(R.string.internet_title)
        // Sans compte ni réseau, la section explique la fonction : texte statique.
        attendreTexte(R.string.internet_intro)
    }

    @Test
    fun ecranNouveauMessage() {
        // Lien d'ouverture direct : le bouton « Écrire » exige la lecture des SMS.
        lancer(accueilFait = true, action = MainActivity.ACTION_COMPOSE)
        attendreTexte(R.string.msg_new_message)
    }

    @Test
    fun sauvegardeOuverte() {
        lancer(accueilFait = true)
        attendreOnglets()
        onglet(R.string.nav_settings).performClick()
        ouvrirReglage(R.string.set_backup)
        // On s'arrête à l'écran : exporter ou restaurer ouvre le sélecteur de fichiers du système.
        attendreTexte(R.string.backup_export_section)
    }

    private fun texte(@StringRes id: Int) = cible.getString(id)

    private fun lancer(accueilFait: Boolean, action: String? = null) {
        runBlocking { cible.app.prefs.setOnboardingDone(accueilFait) }
        val intent = Intent(cible, MainActivity::class.java).apply { if (action != null) setAction(action) }
        scenario = ActivityScenario.launch(intent)
    }

    private fun attendreTexte(@StringRes id: Int) {
        compose.waitUntil(DELAI) { compose.onAllNodes(hasText(texte(id))).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun onglet(@StringRes id: Int) =
        compose.onNode(hasText(texte(id)) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    private fun attendreOnglets() {
        compose.waitUntil(DELAI) {
            compose.onAllNodes(hasText(texte(R.string.nav_messages)) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Les réglages sont dans une liste paresseuse : on fait défiler jusqu'à la ligne avant de la toucher. */
    private fun ouvrirReglage(@StringRes id: Int) {
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(texte(id)))
        compose.onNode(hasText(texte(id)) and hasClickAction()).performClick()
    }

    companion object {
        private const val DELAI = 20_000L

        private val AUTORISATIONS = listOf(
            "READ_CONTACTS", "WRITE_CONTACTS", "READ_CALL_LOG", "WRITE_CALL_LOG",
            "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "POST_NOTIFICATIONS",
            "READ_SMS", "SEND_SMS", "RECEIVE_SMS",
        )

        /**
         * Autorisations accordées au mieux par `pm grant` : les droits SMS et
         * journal d'appels sont « restreints » et le système peut en refuser
         * certains sur une image d'émulateur. Les écrans testés n'en dépendent pas.
         */
        @BeforeClass
        @JvmStatic
        fun autorisations() {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val paquet = instrumentation.targetContext.packageName
            AUTORISATIONS.forEach { p ->
                runCatching {
                    instrumentation.uiAutomation.executeShellCommand("pm grant $paquet android.permission.$p").use {
                        ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()
                    }
                }
            }
        }
    }
}
