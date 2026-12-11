package com.finday.app.core.util

/**
 * Correspondance entre la saisie du clavier (chiffres bruts) et son affichage
 * mis en forme, qui n'ajoute que des espaces (« 034 12 345 67 »). Le curseur
 * est tenu sur la saisie brute ; il se dessine et se place sur l'affichage.
 */
object CurseurSaisie {

    /** Texte affiché : mis en forme si la mise en forme n'ajoute que des espaces, sinon brut. */
    fun affichage(brut: String, misEnForme: String): String =
        if (misEnForme.replace(" ", "") == brut) misEnForme else brut

    /** Position dans l'affichage qui suit le [i]-ième caractère de la saisie. */
    fun versAffichage(affiche: String, i: Int): Int {
        if (i <= 0) return 0
        var n = 0
        affiche.forEachIndexed { k, c ->
            if (c != ' ') {
                n++
                if (n == i) return k + 1
            }
        }
        return affiche.length
    }

    /** Position dans la saisie correspondant à la position [j] de l'affichage. */
    fun versBrut(affiche: String, j: Int): Int = affiche.take(j.coerceIn(0, affiche.length)).count { it != ' ' }

    /** Insère [texte] en [position] ; nouvelle saisie et nouvelle position du curseur. */
    fun inserer(saisie: String, position: Int, texte: String, max: Int): Pair<String, Int> {
        val p = position.coerceIn(0, saisie.length)
        val ajout = texte.take((max - saisie.length).coerceAtLeast(0))
        return (saisie.substring(0, p) + ajout + saisie.substring(p)) to p + ajout.length
    }

    /** Efface le caractère avant [position], comme la touche d'effacement d'un clavier. */
    fun effacer(saisie: String, position: Int): Pair<String, Int> {
        val p = position.coerceIn(0, saisie.length)
        if (p == 0) return saisie to 0
        return saisie.removeRange(p - 1, p) to p - 1
    }
}
