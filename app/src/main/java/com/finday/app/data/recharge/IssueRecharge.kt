package com.finday.app.data.recharge

/**
 * Issue d'une recharge, seule trace gardée de la réponse de l'opérateur. Une
 * réponse USSD n'est ni journalisée ni conservée (CDC 17, comme au clavier) :
 * son texte peut contenir le code de la carte, un solde ou un numéro, et le
 * masquage des longues suites de chiffres ne suffisait pas. L'historique ne
 * garde donc que l'un de ces codes, dans la colonne `reponse` de la table.
 */
object IssueRecharge {
    const val REUSSIE = "reussie"
    const val REFUSEE = "refusee"

    /** Réponse reçue, mais dont on ne sait pas dire si elle annonce une réussite. */
    const val RECUE = "recue"

    private val echecs = listOf(
        "invalide", "non valide", "incorrect", "deja utilise", "deja ete utilise", "echec", "erreur", "refus",
        "impossible", "expire", "invalid", "already used", "failed", "failure", "error", "expired",
        "tsy mety", "diso", "efa nampiasaina",
    )
    private val reussites = listOf(
        "succes", "reussi", "effectue", "recharge de", "rechargement de", "vous avez recu", "nouveau solde",
        "success", "successful", "you have received", "new balance",
        "tafiditra", "voaray", "nahomby",
    )

    /**
     * Classe la réponse sans la garder. Un refus l'emporte : « code invalide,
     * votre solde est de… » n'est pas une réussite. Faute d'indice, [RECUE].
     */
    fun classer(reponse: String?): String? {
        if (reponse.isNullOrBlank()) return null
        val t = sansAccents(reponse.lowercase())
        return when {
            echecs.any { t.contains(it) } -> REFUSEE
            reussites.any { t.contains(it) } -> REUSSIE
            else -> RECUE
        }
    }

    /** Code connu, sinon [RECUE] : une ancienne réponse en clair ne s'affiche plus jamais telle quelle. */
    fun normaliser(stocke: String?): String? = when (stocke) {
        null -> null
        REUSSIE, REFUSEE, RECUE -> stocke
        else -> RECUE
    }

    private fun sansAccents(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
}
