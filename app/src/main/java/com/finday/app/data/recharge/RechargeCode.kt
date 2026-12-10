package com.finday.app.data.recharge

import com.finday.app.core.util.Operator
import java.text.Normalizer
import kotlin.math.abs

/**
 * Ligne de texte lue sur la carte, avec son rectangle en pixels de l'image et
 * la confiance du lecteur (0 à 1).
 */
data class LigneLue(
    val texte: String,
    val gauche: Float,
    val haut: Float,
    val droite: Float,
    val bas: Float,
    val confiance: Float = 1f,
) {
    val centreX: Float get() = (gauche + droite) / 2f
    val centreY: Float get() = (haut + bas) / 2f
}

/** Une lecture de l'image entière : tout le texte (pour l'opérateur) et ses lignes situées (pour le code). */
data class LectureCarte(val texte: String, val lignes: List<LigneLue>)

/** Code trouvé dans le cadre, avec la confiance de sa ligne. */
data class CodeLu(val code: String, val confiance: Float)

/** Ce qu'une recharge a apporté, pour l'historique. */
enum class TypeRecharge { CREDIT, APPELS, INTERNET, OFFRE }

/** Rectangle en pixels de l'image : le cadre de visée reporté sur l'image analysée. */
data class Zone(val gauche: Float, val haut: Float, val droite: Float, val bas: Float)

/**
 * Ce que recharge une carte Airtel : la même carte sert au crédit, aux appels
 * (« Antso M'lay ») ou à Internet, selon le code composé, imprimé sur la carte.
 * Le crédit suit le format des réglages, que la personne peut avoir changé.
 */
enum class UsageAirtel(val modele: String) {
    CREDIT("*888*{code}#"),
    APPELS("*313*{code}#"),
    INTERNET("*230*{code}#"),
}

/**
 * Offres Yas achetées avec le crédit qui vient d'entrer, codes donnés par la
 * personne. [aValider] : Yas répond par un menu (« 1 » valide, « 0 » refuse).
 * Android ne laisse pas une application répondre à un menu USSD : ces offres
 * passent par la fenêtre USSD d'Android, où la personne tape 1. Les autres
 * partent directement et leur réponse s'affiche dans Finday.
 */
enum class OffreYas(val nom: String, val ussd: String, val aValider: Boolean) {
    YELLOW_ONE("Yellow One", "#322*64#", aValider = true),
    YELLOW_500("Yellow 500", "#322*65#", aValider = true),
    YELLOW_SMS("Yellow SMS", "#322*62#", aValider = false),
    MORA_500("M'Ora 500", "#322*20#", aValider = false),
    MORA_ONE("M'Ora One", "#322*21#", aValider = false),
}

/**
 * Règles pures de la recharge par carte à gratter, testées hors appareil.
 * Le code lu n'est jamais conservé ni journalisé (CDC 17) : il ne vit que
 * le temps de composer la demande USSD.
 */
object RechargeCode {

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

    /**
     * Longueur du code selon l'opérateur, relevée sur les cartes : Airtel 15
     * chiffres, Yas et Orange 14. Les numéros de série en ont une autre (Airtel
     * 16, Yas 12, Orange 17) : exiger la bonne longueur suffit à ne jamais
     * prendre l'un pour l'autre. Opérateur inconnu : 14 ou 15.
     */
    fun longueursAttendues(op: Operator?): Set<Int> = when (op) {
        Operator.AIRTEL -> setOf(15)
        Operator.YAS, Operator.ORANGE -> setOf(14)
        else -> setOf(14, 15)
    }

    /**
     * Opérateur d'une lecture : le texte imprimé, sinon la couleur. Si les deux
     * concluent et se contredisent, rien : un code envoyé au mauvais opérateur
     * peut être refusé et compté.
     */
    fun marque(texte: Operator?, couleur: Operator?): Operator? =
        if (texte != null && couleur != null && texte != couleur) null else texte ?: couleur

    /**
     * Chiffres d'un mot lu, confusions de lecture corrigées (O pour 0, l pour 1,
     * S pour 5, B pour 8…), seulement dans un mot fait surtout de chiffres :
     * « Internet » ne devient pas un nombre. Null si le mot n'en est pas un.
     */
    fun chiffres(mot: String): String? {
        val m = mot.trim('.', ',', ':', ';')
        if (m.isEmpty()) return null
        if (m.all { it.isDigit() }) return m
        if (m.length < 4 || m.count { it.isDigit() } * 10 < m.length * 6) return null
        val sortie = StringBuilder(m.length)
        for (ch in m) {
            sortie.append(
                when (ch) {
                    in '0'..'9' -> ch
                    'O', 'o', 'D', 'Q' -> '0'
                    'I', 'l', 'i', '|', '!' -> '1'
                    'Z', 'z' -> '2'
                    'S', 's' -> '5'
                    'G', 'b' -> '6'
                    'B' -> '8'
                    'g', 'q' -> '9'
                    else -> return null
                },
            )
        }
        return sortie.toString()
    }

    /**
     * Codes possibles sur une ligne : suites de groupes de chiffres voisins
     * (« 68083 78171 77787 ») dont la longueur est attendue. Un mot qui n'est
     * pas un nombre coupe la suite. Le code et le numéro de série sont souvent
     * sur la même ligne (carte Yas) : chaque sous-suite est essayée.
     */
    fun candidats(ligne: String, attendues: Set<Int>): List<String> {
        val groupes = ligne.split(Regex("""[\s\-]+""")).filter { it.isNotEmpty() }.map { chiffres(it) }
        val trouves = mutableListOf<String>()
        for (debut in groupes.indices) {
            val suite = StringBuilder()
            for (i in debut until groupes.size) {
                val g = groupes[i] ?: break
                suite.append(g)
                if (suite.length > attendues.max()) break
                if (suite.length in attendues) trouves += suite.toString()
            }
        }
        return trouves.distinct()
    }

    /**
     * Code visé : parmi les lignes dont le centre tombe dans le cadre (élargi
     * d'une hauteur de cadre au-dessus et au-dessous, pour ne pas exiger un
     * placement au millimètre), le code le plus proche du centre du cadre.
     * Deux cartes Yas encore attachées portent deux codes : c'est celle qui
     * est dans le cadre qui compte.
     */
    fun codeVise(lignes: List<LigneLue>, cadre: Zone, op: Operator?): String? = codeLu(lignes, cadre, op)?.code

    /** Comme [codeVise], avec la confiance de la ligne d'où vient le code. */
    fun codeLu(lignes: List<LigneLue>, cadre: Zone, op: Operator?): CodeLu? {
        val attendues = longueursAttendues(op)
        val marge = cadre.bas - cadre.haut
        val milieu = (cadre.haut + cadre.bas) / 2f
        return lignes
            .filter { it.centreX in cadre.gauche..cadre.droite && it.centreY in (cadre.haut - marge)..(cadre.bas + marge) }
            .sortedBy { abs(it.centreY - milieu) }
            .firstNotNullOfOrNull { l -> candidats(l.texte, attendues).firstOrNull()?.let { CodeLu(it, l.confiance) } }
    }

    /**
     * Confiance à partir de laquelle deux lectures identiques suffisent. En
     * dessous, le lecteur doute d'au moins un caractère de la ligne : comme
     * Yas et Orange partent sans confirmation, une troisième lecture identique
     * est exigée, pour qu'un chiffre mal lu deux fois de suite ne parte pas.
     */
    const val CONFIANCE_SURE = 0.8f

    fun lecturesExigees(confiance: Float): Int = if (confiance >= CONFIANCE_SURE) 2 else 3

    /**
     * Réponse de l'opérateur gardée dans l'historique, sans le code de la carte
     * (CDC 17) : un message d'erreur peut le répéter. Toute suite d'au moins
     * douze chiffres (espaces et tirets compris) est masquée ; montants, soldes,
     * dates et numéros de téléphone sont plus courts et restent lisibles.
     */
    fun reponseSansCode(reponse: String): String =
        reponse.replace(Regex("""\d(?:[ \-]?\d){11,}"""), "•••").trim()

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
 * [required] fois parmi les [window] dernières lectures. Comme la recharge
 * part dès la lecture, c'est la protection contre un chiffre mal lu sur une
 * image floue.
 *
 * Trois lectures identiques d'affilée valident toujours le code. Les lectures
 * n'ont plus à se suivre pour autant : une seule lecture parasite ne remet plus
 * le compte à zéro, ce qui rendait le scan lent sur une image un peu instable.
 * Mais alors le code doit devancer tout autre d'au moins deux lectures : deux
 * versions qui alternent (A, B, A, B, A) n'en valident aucune.
 */
class StableReading(private val required: Int = 3, private val window: Int = 6) {
    private val recentes = ArrayDeque<String>()

    /**
     * Retourne le code une fois confirmé, sinon null. Une lecture vide est ignorée.
     * [exiger] : lectures identiques demandées pour celle-ci (plus quand le lecteur doute).
     */
    fun offer(code: String?, exiger: Int = required): String? {
        if (code == null) return null
        recentes.addLast(code)
        if (recentes.size > window) recentes.removeFirst()
        // Le plus sûr : les dernières lectures sont toutes identiques (comportement d'origine).
        if (recentes.size >= exiger && recentes.takeLast(exiger).all { it == code }) return code
        // Sinon, assez de lectures identiques parmi les récentes, et nettement devant les autres.
        val comptes = recentes.groupingBy { it }.eachCount()
        val pour = comptes[code] ?: 0
        val contre = comptes.filterKeys { it != code }.values.maxOrNull() ?: 0
        return if (pour >= exiger && contre <= pour - 2) code else null
    }

    fun reset() = recentes.clear()
}
