package com.finday.app.unichat

import com.finday.app.core.system.Distribution
import com.finday.app.unichat.donnees.TypeRecherche
import com.finday.app.unichat.donnees.typeRecherche

/**
 * L'identifiant Finday d'un compte : son nom d'utilisateur. Un compte sans
 * numéro (téléphone sans carte SIM, connecté par Google) ne se trouve pas par
 * la découverte des contacts ; il se donne par son identifiant, en texte ou en
 * QR code.
 *
 * Format du QR code, volontairement court (plus le code est petit, mieux il
 * se lit) et sans donnée sensible : `finday:compte:<nom d'utilisateur>`, sans
 * « @ » et en minuscules. Exemple : `finday:compte:marie.r`.
 */
object CompteFinday {
    const val PREFIXE_QR = "finday:compte:"

    /**
     * Lien de téléchargement joint à un partage : l'autre personne peut ne pas
     * encore avoir Finday. Fiche du Play Store pour la variante Google Play.
     */
    val LIEN_TELECHARGEMENT: String get() = Distribution.lienTelechargement

    /** « marie.r » devient « @marie.r » ; une saisie qui en a déjà un n'en reçoit pas deux. */
    fun affiche(pseudo: String): String = "@" + pseudo.trim().removePrefix("@")

    /** Contenu du QR code d'un compte, ou null si le nom d'utilisateur n'est pas valide. */
    fun contenuQr(pseudo: String): String? {
        val propre = pseudo.trim().removePrefix("@").lowercase()
        return if (typeRecherche("@$propre") == TypeRecherche.PSEUDO) PREFIXE_QR + propre else null
    }

    /**
     * Nom d'utilisateur lu dans un QR code, ou null si ce n'est pas un QR de
     * compte Finday. Le contenu vient d'un tiers : il est revalidé comme une
     * saisie, jamais envoyé tel quel au serveur.
     */
    fun pseudoDepuisQr(texte: String): String? {
        val t = texte.trim()
        if (!t.startsWith(PREFIXE_QR, ignoreCase = true)) return null
        val pseudo = t.substring(PREFIXE_QR.length).trim().removePrefix("@").lowercase()
        return pseudo.takeIf { typeRecherche("@$it") == TypeRecherche.PSEUDO }
    }
}
