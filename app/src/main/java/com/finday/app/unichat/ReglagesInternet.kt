package com.finday.app.unichat

/**
 * Réglages des discussions Internet (épingle, archive, sourdine) : la partie pure,
 * sans Android, qui se teste telle quelle. Ils voyagent par le mécanisme de
 * préférences du web, donc dans le format de ses identifiants de discussion.
 */
object ReglagesInternet {
    /** Plus grande date qu'un JavaScript sait lire : la sourdine du web la prend pour « sans fin ». */
    const val SANS_FIN = 8_640_000_000_000_000L

    /**
     * Identifiant de discussion du web pour une adresse interne : « g:<groupe> » pour un
     * groupe, « d:<a>:<b> » (identifiants triés) pour une discussion à deux. Null si
     * l'adresse n'est ni celle d'un compte ni celle d'un groupe.
     */
    fun conversationDeCle(cle: String, moi: String): String? {
        AdresseInterne.idGroupe(cle)?.let { return "g:$it" }
        val autre = AdresseInterne.idCompte(cle) ?: return null
        val (x, y) = listOf(moi, autre).sorted()
        return "d:$x:$y"
    }

    /** Fin de sourdine à transmettre : 0 la lève, une date trop lointaine devient « sans fin ». */
    fun muetJusqua(jusqua: Long): Long = if (jusqua <= 0L) 0L else minOf(jusqua, SANS_FIN)
}
