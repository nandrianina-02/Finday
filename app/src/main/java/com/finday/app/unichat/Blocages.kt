package com.finday.app.unichat

import android.content.Context
import com.finday.app.R
import com.finday.app.unichat.donnees.CarteProfil
import com.finday.app.unichat.donnees.DemandeBlocage
import com.finday.app.unichat.donnees.DemandeSignalement
import com.finday.app.unichat.donnees.MessageSignale
import com.finday.app.unichat.donnees.messageErreur
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** Motifs d'un signalement (MOTIFS_SIGNALEMENT, packages/shared), dans l'ordre où la feuille les propose. */
enum class MotifSignalement(val code: String) {
    SPAM("spam"),
    HARCELEMENT("harcelement"),
    INAPPROPRIE("inapproprie"),
    USURPATION("usurpation"),
    AUTRE("autre"),
}

/**
 * Comptes Internet bloqués et signalements (docs/FINDAY.md §13 d'UniChat).
 *
 * Le filtrage se fait sur le serveur : un compte bloqué ne peut plus
 * m'écrire, m'appeler, m'ajouter à un groupe ni me trouver, sans l'apprendre.
 * L'application ne garde que la liste des identifiants, pour afficher le
 * bandeau et couper la saisie ; elle est relue au serveur de temps en temps,
 * car un blocage posé sur le web doit aussi valoir ici.
 */
class BlocagesInternet(context: Context, private val internet: Internet) {
    private val contexte = context.applicationContext
    private val prefs by lazy { contexte.getSharedPreferences("unichat_blocages", Context.MODE_PRIVATE) }

    /** Change à chaque écriture de la liste : relance la lecture des flux. */
    private val version = MutableStateFlow(0)
    private var relueLe = 0L

    /** Identifiants des comptes que j'ai bloqués (compte connecté ; vide sans compte). */
    val bloques: Flow<Set<String>> =
        combine(internet.etat, version) { _, _ -> lire(internet.compteConnecte()) }.distinctUntilChanged()

    fun estBloque(compteId: String): Flow<Boolean> = bloques.map { compteId in it }.distinctUntilChanged()

    /** La liste locale telle quelle, pour la valeur initiale d'un écran (évite un premier affichage vide). */
    fun actuels(): Set<String> = lire(internet.compteConnecte())

    /** La liste du serveur, avec noms et photos ; elle remplace la liste locale. */
    suspend fun liste(): Result<List<CarteProfil>> {
        val compte = internet.compteConnecte() ?: return Result.failure(IllegalStateException(contexte.getString(R.string.internet_non_connecte)))
        return internet.api { this.bloques() }.map { reponse ->
            ecrire(compte, reponse.bloques.map { it.id }.toSet())
            relueLe = System.currentTimeMillis()
            reponse.bloques
        }
    }

    /** Relecture discrète à l'ouverture d'une discussion, au plus toutes les cinq minutes. */
    suspend fun rafraichir() {
        if (System.currentTimeMillis() - relueLe < RELECTURE_MS || !internet.connecte()) return
        liste()
    }

    suspend fun bloquer(compteId: String): Resultat = changer(compteId, bloque = true)

    /** Entrée « blocage » du journal temps réel : la liste locale suit sans attendre la relecture. */
    fun appliquer(compteId: String, bloque: Boolean) {
        val compte = internet.compteConnecte() ?: return
        val ids = lire(compte).toMutableSet()
        if (if (bloque) ids.add(compteId) else ids.remove(compteId)) ecrire(compte, ids)
    }

    suspend fun debloquer(compteId: String): Resultat = changer(compteId, bloque = false)

    private suspend fun changer(compteId: String, bloque: Boolean): Resultat {
        val compte = internet.compteConnecte()
        if (compte == null || !internet.connecte()) return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        val r = internet.api { if (bloque) this.bloquer(DemandeBlocage(compteId)) else this.debloquer(compteId) }
        return r.fold(
            onSuccess = {
                ecrire(compte, if (bloque) lire(compte) + compteId else lire(compte) - compteId)
                Resultat.Reussi
            },
            onFailure = { echec(it) },
        )
    }

    /**
     * Les derniers messages reçus de ce compte dans notre discussion à deux,
     * du plus ancien au plus récent : ce que la personne accepte de joindre.
     * Seulement des messages lisibles et reçus de lui, jamais les miens.
     */
    suspend fun messagesAJoindre(compteId: String, nombre: Int = MESSAGES_JOINTS): List<MessageSignale> =
        internet.messages(compteId).first()
            .asSequence()
            .filter { !it.sortant && it.de == compteId && it.etat == EtatMessageInternet.RECU && it.texte.isNotBlank() && UUID.matches(it.id) }
            .take(nombre)
            .map { MessageSignale(it.id, it.de, it.texte.take(LIMITE_TEXTE), it.date.coerceAtLeast(0L)) }
            .toList()
            .asReversed()

    /**
     * Signale le compte. Les messages ne partent que si [joindre] est vrai :
     * chiffrés de bout en bout, le serveur ne les a pas, c'est donc
     * l'application qui les envoie en clair, avec l'accord explicite de la
     * personne. Rien n'en est journalisé.
     */
    suspend fun signaler(compteId: String, motif: MotifSignalement, details: String, joindre: Boolean, bloquer: Boolean): Resultat {
        val compte = internet.compteConnecte()
        if (compte == null || !internet.connecte()) return Resultat.Echec(contexte.getString(R.string.internet_non_connecte), "deconnecte")
        val messages = if (joindre) messagesAJoindre(compteId) else emptyList()
        val demande = DemandeSignalement(
            type = "personne",
            cible = compteId,
            motif = motif.code,
            messages = messages,
            bloquer = bloquer,
            details = details.trim().take(LIMITE_DETAILS).ifEmpty { null },
        )
        return internet.api { this.signaler(demande) }.fold(
            onSuccess = {
                if (bloquer) ecrire(compte, lire(compte) + compteId)
                Resultat.Reussi
            },
            onFailure = { echec(it) },
        )
    }

    private fun echec(e: Throwable): Resultat {
        if (e is CancellationException) throw e
        return Resultat.Echec(messageErreur(contexte, e), (e as? com.finday.app.unichat.donnees.ErreurServeur)?.code)
    }

    private fun cle(compte: String) = "bloques_$compte"

    private fun lire(compte: String?): Set<String> =
        if (compte == null) emptySet() else runCatching { prefs.getStringSet(cle(compte), emptySet()).orEmpty().toSet() }.getOrDefault(emptySet())

    private fun ecrire(compte: String, ids: Set<String>) {
        // Copie : SharedPreferences ne doit pas garder une référence à un ensemble modifiable.
        prefs.edit().putStringSet(cle(compte), HashSet(ids)).apply()
        // Atomique : un blocage reçu en temps réel et un autre posé à l'écran au même instant
        // donnaient la même version, et le second ne relançait pas la lecture.
        version.update { it + 1 }
    }

    companion object {
        /** MESSAGES_SIGNALES de packages/shared : le serveur en refuse davantage. */
        const val MESSAGES_JOINTS = 5
        /** LIMITE_DETAILS_SIGNALEMENT de packages/shared. */
        const val LIMITE_DETAILS = 500
        /** LIMITE_TEXTE du protocole : un texte plus long serait refusé. */
        private const val LIMITE_TEXTE = 4096
        private const val RELECTURE_MS = 5 * 60_000L
        private val UUID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    }
}
