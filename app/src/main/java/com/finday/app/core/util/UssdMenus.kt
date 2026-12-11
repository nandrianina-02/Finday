package com.finday.app.core.util

import com.finday.app.data.recharge.OffreYas

/**
 * Codes USSD qui ouvrent un menu à valider. Android ne transmet à une
 * application que le premier message d'un code et ferme aussitôt la session :
 * pour un achat d'offre Yas (« 1 pour confirmer, 0 pour annuler »), l'opérateur
 * ne reçoit jamais la réponse et finit par « Merci d'avoir utilisé le service ».
 * Ces codes sont donc confiés à la fenêtre USSD du système, qui sait répondre.
 */
object UssdMenus {
    /** Nombre de codes appris retenus ; les plus anciens laissent la place. */
    const val MAX = 30

    /** Codes connus pour demander une confirmation, sans attendre d'apprentissage. */
    val CONNUS: Set<String> = OffreYas.entries.filter { it.aValider }.map { it.ussd }.toSet()

    private val longueSuite = Regex("\\d{5,}")

    /**
     * Vrai pour un code de service court. Un code portant un numéro de carte de
     * recharge, un numéro de téléphone ou un code secret (une suite de cinq
     * chiffres ou plus) n'est jamais conservé (CDC 17).
     */
    fun retenable(code: String): Boolean =
        PhoneNumbers.isUssd(code) && code.length <= 16 && !longueSuite.containsMatchIn(code)

    /** Le code doit-il ouvrir directement la fenêtre du système ? */
    fun parSysteme(code: String, appris: Set<String>): Boolean = code in CONNUS || code in appris
}
