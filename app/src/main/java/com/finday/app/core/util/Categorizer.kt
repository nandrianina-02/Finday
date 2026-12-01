package com.finday.app.core.util

/** Catégories automatiques de conversations (CDC 6). */
enum class Category(val key: String) {
    PERSONAL("personal"),
    SERVICES("services"),
    CODES("codes"),
    PROMOTIONS("promotions");

    companion object {
        fun of(key: String?): Category? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Classement local par règles (CDC 6) : aucune donnée n'est envoyée pour
 * classer. L'utilisateur peut toujours corriger la catégorie d'un expéditeur.
 */
object Categorizer {

    private val argent = listOf(
        "mvola", "orange money", "airtel money", "solde", "transfert", "retrait",
        "dépôt", "depot", "vous avez reçu", "vous avez recu", "a été débité", "a ete debite",
        "crédité", "credite", "facture", "paiement", "banque", "compte n", "transaction",
        "ref:", "réf", "frais", "montant", "recharge", "forfait", "internet", "bundle",
        "votre ligne", "unités", "unites", "bonus",
    )

    private val promo = listOf(
        "promo", "offre", "profitez", "gagnez", "gagner", "réduction", "reduction",
        "remise", "soldes", "jusqu'à", "jusqu'a", "gratuit", "concours", "tirage",
        "abonnez", "stop au", "envoyez stop", "pour vous désabonner", "pour vous desabonner",
        "%", "nouveau !", "seulement", "exclusiv", "cadeau",
    )

    fun categorize(address: String?, body: String?, isContact: Boolean): Category {
        val texte = body.orEmpty().lowercase()
        if (Otp.extract(body) != null && !isContact) return Category.CODES
        if (isContact) return Category.PERSONAL

        val service = PhoneNumbers.isAlphanumeric(address) || PhoneNumbers.isShortCode(address)
        val scorePromo = promo.count { texte.contains(it) }
        val scoreArgent = argent.count { texte.contains(it) }

        return when {
            service && scorePromo >= 2 && scorePromo > scoreArgent -> Category.PROMOTIONS
            service -> Category.SERVICES
            scoreArgent >= 2 -> Category.SERVICES
            scorePromo >= 2 -> Category.PROMOTIONS
            else -> Category.PERSONAL
        }
    }

    /** Messages affichés en cartes plutôt qu'en bulles (CDC 6) : ce ne sont pas des conversations. */
    fun showsAsCards(category: Category): Boolean = category != Category.PERSONAL
}
