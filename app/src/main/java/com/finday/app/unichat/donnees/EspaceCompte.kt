package com.finday.app.unichat.donnees

import android.content.Context
import com.finday.app.core.log.Journal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/** Attente laissée aux travaux du compte pour s'achever à la fermeture, avant de renoncer à fermer la base. */
private const val DELAI_ARRET = 5_000L

/**
 * Tout ce qui appartient à un compte sur l'appareil : son trousseau, sa
 * base, ses clés, son temps réel. Comme sur le web (une base par compte),
 * deux comptes qui se succèdent sur le téléphone ne se mélangent pas, et se
 * déconnecter ne fait que fermer la session : les discussions restent.
 */
class EspaceCompte(
    contexte: Context,
    reseau: Reseau,
    serveur: String,
    val session: Session,
    val moi: String,
    portee: CoroutineScope,
) {
    /**
     * Portée propre au compte, enfant de celle de l'application (même répartiteur, même
     * gestionnaire d'erreurs) : la refermer arrête tout ce que la messagerie a lancé (file des
     * trames, envois, reconnexion) sans toucher au reste de Finday. Déclarée avant la messagerie,
     * qui la reçoit.
     */
    private val travail = SupervisorJob(portee.coroutineContext[Job])
    private val porteeCompte = CoroutineScope(portee.coroutineContext + travail)

    private val trousseau = Trousseau(contexte, moi)
    val base = Base(contexte, moi)
    val cles = ClesAppareil(reseau.api, trousseau)
    val liaison = LiaisonAppareil(contexte, reseau.api, cles, base)
    val annuaire = Annuaire(reseau.api, base)
    val messagerie = Messagerie(
        reseau.client, serveur, cles, Dechiffreur(cles, trousseau, moi), Chiffreur(reseau.api, cles, trousseau, moi), annuaire, base, moi, porteeCompte,
        // Atteint seulement quand la vérification a déjà confirmé la fin de la session.
        surSessionFermee = { if (session.etat.value is EtatSession.Connecte) session.oublier("temps_reel") },
        // Faux seulement si le serveur confirme que la session est finie : une coupure réseau ne la ferme pas.
        sessionValide = {
            session.connecte { reseau.api.moi() }
            session.etat.value is EtatSession.Connecte
        },
    ).also { it.rafraichirGroupes = { annuaire.rafraichirGroupes() } }

    private val _chiffrement = MutableStateFlow(EtatChiffrement.PREPARATION)
    val chiffrement: StateFlow<EtatChiffrement> = _chiffrement.asStateFlow()

    /**
     * Les clés d'abord, le temps réel ensuite (lancé par la façade Internet,
     * seulement quand Finday est au premier plan) : un appareil sans clés qui
     * accuserait réception du journal perdrait des messages qu'il ne peut pas lire.
     */
    suspend fun preparer() {
        _chiffrement.value = EtatChiffrement.PREPARATION
        val etat = try {
            cles.preparer()
        } catch (e: ErreurServeur) {
            session.apresRefus(e)
            EtatChiffrement.INDISPONIBLE
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Trousseau momentanément illisible (Keystore pas prêt) ou écriture refusée : sans cette
            // prise, l'état restait « préparation » pour toute la session, sans nouvel essai.
            // INDISPONIBLE est retenté au prochain retour au premier plan. Seul le type est noté.
            Journal.event("internet_cles", "preparation_echec_" + e.javaClass.simpleName)
            EtatChiffrement.INDISPONIBLE
        }
        _chiffrement.value = etat
        if (etat == EtatChiffrement.PRET) {
            annuaire.rafraichirGroupes()
        }
    }

    /**
     * Réveil par Firebase, Finday fermée : si l'identité et le numéro d'appareil sont déjà
     * sur le téléphone, les clés sont tenues pour prêtes sans interroger le serveur, et la
     * synchronisation part aussitôt. La vérification complète ([preparer]) suit la
     * synchronisation : elle coûtait plusieurs allers-retours avant chaque notification.
     */
    fun preparerLocal(): Boolean {
        if (cles.identite() == null || cles.appareil()?.numero == null) return false
        _chiffrement.value = EtatChiffrement.PRET
        return true
    }

    /**
     * Arrêt ordonné : réception coupée, travaux du compte annulés puis attendus, file des trames
     * fermée, enfin la base si [fermerBase]. La base n'est fermée que si plus rien ne peut y
     * écrire : un travail qui n'a pas rendu la main dans le délai la laisse ouverte, et l'appelant
     * ne la fait fermer que pour un espace que personne d'autre ne tient (une lecture en cours sur
     * une base fermée planterait). À lancer hors de la portée du compte, qui ne peut s'attendre elle-même.
     */
    suspend fun fermer(fermerBase: Boolean) {
        messagerie.arreter()
        travail.cancel()
        val fini = withTimeoutOrNull(DELAI_ARRET) { travail.join() } != null
        messagerie.fermerFile()
        if (fermerBase && fini) base.close()
    }
}
