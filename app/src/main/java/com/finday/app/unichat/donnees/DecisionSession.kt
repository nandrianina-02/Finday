package com.finday.app.unichat.donnees

/**
 * Quand Finday a-t-il le droit d'oublier la session ? Presque jamais : un 401 isolé
 * peut venir d'un jeton momentanément absent de la requête, d'une course avec le
 * renouvellement du jeton ou d'un serveur qui redémarre. Le compte ne doit se
 * détacher que si le serveur le confirme sans ambiguïté. Partie pure, testée.
 */
object DecisionSession {
    /** Code du serveur quand un ancien jeton est réutilisé : la session est fermée par sécurité. */
    const val SESSION_COMPROMISE = "session_compromise"

    const val MOTIF_COMPROMISE = "session_compromise"
    const val MOTIF_CONFIRME = "401_confirme"

    /**
     * Le motif d'oubli (pour le journal), ou null s'il ne faut rien oublier. [verifier]
     * refait un appel authentifié (GET /api/moi) après une courte pause et rend son
     * erreur, ou null s'il a réussi : il n'est appelé que si le premier refus est un 401
     * ambigu.
     */
    suspend fun motifOubli(premier: ErreurServeur, verifier: suspend () -> Throwable?): String? {
        if (premier.statut != 401) return null
        if (premier.code == SESSION_COMPROMISE) return MOTIF_COMPROMISE
        val second = verifier()
        return if (second is ErreurServeur && second.statut == 401) MOTIF_CONFIRME else null
    }
}
