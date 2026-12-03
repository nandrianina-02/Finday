package com.finday.app.data.money

/** Service de mobile money reconnu d'après l'expéditeur du SMS. */
enum class MoneyService(val label: String) {
    MVOLA("MVola"),
    ORANGE_MONEY("Orange Money"),
    AIRTEL_MONEY("Airtel Money"),
}

/** Sens d'une opération : argent reçu, argent sorti, ou indéterminé. */
enum class MoneyDirection { IN, OUT, UNKNOWN }

/**
 * Opération lue dans un SMS de confirmation. Montants en ariary ; les
 * centimes éventuels (« Ar 84.84 ») sont conservés.
 */
data class MoneyTx(
    val service: MoneyService,
    val date: Long,
    val direction: MoneyDirection,
    /** Montant de l'opération ; null si le SMS ne donne que le solde. */
    val amount: Double?,
    val fee: Double?,
    /** Solde annoncé après l'opération, s'il figure dans le SMS. */
    val balance: Double?,
    /** Numéro de l'autre partie, s'il figure dans le SMS. */
    val counterpart: String?,
    val excerpt: String,
    val smsId: Long = 0L,
    val threadId: Long = 0L,
)

/**
 * Lecture locale des SMS de MVola, Orange Money et Airtel Money (carnet
 * mobile money). Rien n'est envoyé : tout se passe sur le téléphone. Les
 * formulations changent d'un opérateur et d'une année à l'autre, d'où une
 * lecture par mots-clés tolérante, en français, en malgache et en anglais.
 * Un SMS sans montant ni solde (promotion, information) est ignoré.
 */
object MoneyParser {

    /** Service correspondant à l'expéditeur, ou null s'il ne s'agit pas de mobile money. */
    fun serviceOf(address: String?): MoneyService? {
        val a = address?.lowercase()?.filter { it.isLetterOrDigit() } ?: return null
        return when {
            "mvola" in a -> MoneyService.MVOLA
            "orangemoney" in a -> MoneyService.ORANGE_MONEY
            "airtelmoney" in a -> MoneyService.AIRTEL_MONEY
            else -> null
        }
    }

    // Montant collé à « Ar » / « MGA », avant ou après. Les séparateurs de
    // milliers (espace, espace insécable, point) et décimaux (virgule, point)
    // sont démêlés par [toAmount].
    // Groupes de milliers séparés par un seul caractère, puis éventuels
    // centimes : « Réf 123. 5 000 Ar » ne doit pas devenir 123,5.
    private const val NOMBRE = """(?:[0-9]{1,3}(?:[   .,][0-9]{3})+|[0-9]+)(?:[.,][0-9]{1,2})?"""
    private val montantApres = Regex("""($NOMBRE)\s*(?:ar\b|ariary|mga\b)""", RegexOption.IGNORE_CASE)
    private val montantAvant = Regex("""(?:\bar|\bmga)\s*\.?\s*($NOMBRE)""", RegexOption.IGNORE_CASE)
    private val telephone = Regex("""(?<![0-9])(?:\+?261|0)?3[2-9][ .]?[0-9]{2}[ .]?[0-9]{3}[ .]?[0-9]{2}(?![0-9])""")

    private val motsSolde = listOf("solde", "balance", "toe-bola", "toe bola", "reste", "disponible", "sisa")
    private val motsFrais = listOf("frais", "fee", "sarany", "commission")

    private val entreeForte = listOf(
        "vous avez reçu", "vous avez recu", "vous a envoyé", "vous a envoye", "vous a transféré", "vous a transfere",
        "received", "nahazo", "nandray", "voaray", "a été crédité", "a ete credite", "dépôt", "depot", "cash in", "deposit",
    )
    private val sortie = listOf(
        "vous avez envoyé", "vous avez envoye", "envoyé à", "envoye a", "transféré à", "transfere a", "nandefa",
        "retrait", "withdraw", "paiement", "payé", "payment", "achat", "débité", "debite", "sent", "cash out",
        "nividy", "nanala", "nandoa", "transfert de",
    )
    private val entreeFaible = listOf("reçu", "recu", "crédit", "credit")

    fun parse(service: MoneyService, body: String, date: Long): MoneyTx? {
        val bas = body.lowercase()
        // Codes de vérification et messages de connexion : ce ne sont pas des opérations.
        if ("code" in bas && ("otp" in bas || "vérification" in bas || "verification" in bas || "secret" in bas)) return null

        data class Trouve(val debut: Int, val valeur: Double)
        val trouves = (montantApres.findAll(body) + montantAvant.findAll(body))
            .mapNotNull { m -> toAmount(m.groupValues[1])?.let { Trouve(m.range.first, it) } }
            .distinctBy { it.debut to it.valeur }
            .sortedBy { it.debut }
            .toList()

        var solde: Double? = null
        var frais: Double? = null
        val principaux = mutableListOf<Double>()
        trouves.forEach { t ->
            // Le mot qui précède le montant (dans les 30 caractères) décide de son rôle.
            val avant = bas.substring(maxOf(0, t.debut - 30), t.debut)
            when {
                motsSolde.any { it in avant } -> if (solde == null) solde = t.valeur
                motsFrais.any { it in avant } -> if (frais == null) frais = t.valeur
                else -> principaux += t.valeur
            }
        }
        val montant = principaux.firstOrNull()
        if (montant == null && solde == null) return null

        val sens = when {
            entreeForte.any { it in bas } -> MoneyDirection.IN
            sortie.any { it in bas } -> MoneyDirection.OUT
            entreeFaible.any { it in bas } -> MoneyDirection.IN
            else -> MoneyDirection.UNKNOWN
        }
        // Un montant sans sens reconnu et sans solde ressemble à une promotion.
        if (sens == MoneyDirection.UNKNOWN && solde == null) return null

        val tiers = telephone.find(body)?.value?.filter { it.isDigit() || it == '+' }
            ?: Regex("""@\s*([0-9]{9,10})""").find(body)?.groupValues?.get(1)
        return MoneyTx(
            service = service,
            date = date,
            direction = if (montant == null) MoneyDirection.UNKNOWN else sens,
            amount = montant,
            fee = frais,
            balance = solde,
            counterpart = tiers,
            excerpt = body.replace('\n', ' ').take(180),
        )
    }

    /**
     * « 20 000 », « 1.000 », « 12 300,00 », « 84.84 » → nombre. Un dernier
     * groupe de trois chiffres après un point ou une virgule est un séparateur
     * de milliers ; sinon c'est la partie décimale.
     */
    fun toAmount(raw: String): Double? {
        val s = raw.filter { it.isDigit() || it == '.' || it == ',' }
        if (s.isEmpty()) return null
        val dernier = maxOf(s.lastIndexOf('.'), s.lastIndexOf(','))
        if (dernier < 0) return s.toDoubleOrNull()
        val apres = s.substring(dernier + 1)
        val entier = s.substring(0, dernier).filter { it.isDigit() }
        return if (apres.length == 3 && apres.all { it.isDigit() }) {
            (entier + apres).toDoubleOrNull()
        } else {
            "$entier.$apres".toDoubleOrNull()
        }
    }
}
