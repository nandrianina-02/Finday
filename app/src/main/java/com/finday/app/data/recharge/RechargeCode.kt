package com.finday.app.data.recharge

import com.finday.app.core.util.Operator
import java.text.Normalizer

/**
 * Règles pures de la recharge par carte à gratter, testées hors appareil.
 * Le code lu n'est jamais conservé ni journalisé (CDC 17) : il ne vit que
 * le temps de composer la demande USSD.
 */
object RechargeCode {

    /** Longueur admise d'un code de recharge imprimé (les cartes vont de 12 à 16 chiffres). */
    val LONGUEUR = 10..20

    /**
     * Code de recharge dans le texte lu : la plus longue suite de chiffres,
     * groupes séparés par une espace ou un tiret compris (« 1234 5678 9012 34 »).
     * Null si aucune suite n'a une longueur plausible.
     */
    fun extract(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val suites = Regex("""\d(?:[\d]|[ \-](?=\d))*""").findAll(text)
            .map { m -> m.value.filter { it.isDigit() } }
            .filter { it.length in LONGUEUR }
            .toList()
        return suites.maxByOrNull { it.length }
    }

    /**
     * Un format valide contient « {code} » et n'a que des chiffres, * et # :
     * soit un code USSD (« #321*{code}# », « *888*{code}# »), soit un numéro
     * appelé suivi du code (« 202{code} » chez Orange, recharge par appel).
     */
    fun isValidTemplate(template: String?): Boolean {
        val t = template?.trim().orEmpty()
        val reste = t.replace("{code}", "")
        return "{code}" in t && reste.isNotEmpty() && reste.all { it.isDigit() || it == '*' || it == '#' } &&
            (isUssd(t) || reste.all { it.isDigit() })
    }

    /** Code USSD (réponse lue par Finday) plutôt que numéro à appeler. */
    fun isUssd(template: String): Boolean {
        val t = template.trim()
        return (t.startsWith("*") || t.startsWith("#")) && t.endsWith("#")
    }

    fun ussd(template: String, code: String): String = template.trim().replace("{code}", code)

    /**
     * Opérateur de la carte d'après le texte lu en entier. Le nom imprimé ne
     * suffit pas : sur la carte Yas il n'y a aucun nom (seulement « #321* »),
     * et sur la carte Orange il n'est que dans un petit logo que l'OCR ne lit
     * pas. On additionne donc des indices : le nom (poids 3), le format de
     * recharge imprimé (« #321* », « *888* », « 202 »), puis des mots propres
     * à la carte. L'opérateur doit avoir au moins 2 points et strictement plus
     * que le suivant, sinon null : mieux vaut ne rien conclure que se tromper,
     * un code envoyé au mauvais opérateur peut être refusé et compté.
     */
    fun brandOf(text: String?): Operator? {
        val t = normaliser(text)
        if (t.isBlank()) return null
        val points = INDICES.mapValues { (_, regles) ->
            regles.sumOf { (motif, poids) -> if (motif.containsMatchIn(t)) poids else 0 }
        }
        val classes = points.entries.sortedByDescending { it.value }
        val premier = classes.first()
        val second = classes.getOrNull(1)?.value ?: 0
        return if (premier.value >= 2 && premier.value > second) premier.key else null
    }

    /**
     * Opérateur d'après les couleurs de la carte, quand le texte n'a rien
     * donné : rouge Airtel, jaune Yas. Les parts sont des fractions de pixels
     * très saturés (0 à 1). Orange n'est jamais déduit de la couleur : sa carte
     * est crème avec de petites touches orange, trop peu pour trancher.
     */
    fun brandOfColors(red: Float, yellow: Float): Operator? = when {
        red >= COULEUR_MIN && red >= 2f * yellow -> Operator.AIRTEL
        yellow >= COULEUR_MIN && yellow >= 2f * red -> Operator.YAS
        else -> null
    }

    /** Part minimale de pixels de la couleur de marque dans l'image pour la retenir. */
    private const val COULEUR_MIN = 0.12f

    /** Minuscules, sans accents, espaces réduits : l'OCR varie sur la casse et les accents. */
    private fun normaliser(text: String?): String =
        Normalizer.normalize(text.orEmpty().lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("\\s+"), " ")

    private fun r(motif: String) = Regex(motif)

    /**
     * Indices par opérateur, relevés sur de vraies cartes lues par l'OCR
     * (le « * » est souvent lu « " » ou « ° », d'où des motifs sans lui ; le
     * « 0 » est lu à la place du « o » dans « orange »).
     */
    private val INDICES: Map<Operator, List<Pair<Regex, Int>>> = mapOf(
        Operator.YAS to listOf(
            r("""\byas\b|telma""") to 3,
            r("""#\s?321""") to 3,
            r("""moramora""") to 2,
            r("""service client\s?:?\s?800""") to 2,
            r("""tsindrio""") to 1,
        ),
        Operator.ORANGE to listOf(
            r("""[o0]range""") to 3,
            r("""grattez""") to 2,
            r("""kikiso eto""") to 2,
            r("""hampiditra""") to 2,
            r("""pour recharger|appelez""") to 1,
            r("""\b202\b""") to 1,
        ),
        Operator.AIRTEL to listOf(
            r("""a[il1]rte[l1i]""") to 3,
            r("""\b888\b""") to 2,
            r("""miafina""") to 2,
            r("""raha (credit|internet)|antso m""") to 1,
            r("""\b(230|313)\b""") to 1,
        ),
    )
}

/**
 * Lecture stable : un code n'est retenu qu'après avoir été lu à l'identique
 * plusieurs fois de suite. Comme la recharge part dès la lecture, c'est la
 * protection contre un chiffre mal lu sur une image floue.
 */
class StableReading(private val required: Int = 3) {
    private var dernier: String? = null
    private var compte = 0

    /** Retourne le code une fois confirmé, sinon null. */
    fun offer(code: String?): String? {
        if (code == null) return null
        if (code == dernier) compte++ else {
            dernier = code
            compte = 1
        }
        return if (compte >= required) code else null
    }

    fun reset() {
        dernier = null
        compte = 0
    }
}
