package com.finday.app.core.util

/**
 * Messages faits seulement d'émojis : ils s'affichent en grand, sans bulle,
 * et un émoji seul est animé. Le découpage est fait ici plutôt qu'avec
 * BreakIterator, dont la prise en charge des séquences d'émojis varie selon
 * la version d'Android : une famille ou un drapeau doit compter pour un.
 */
object Emojis {

    /** Au-delà, le message reste une bulle ordinaire. */
    const val MAX_EN_GRAND = 3

    private const val ZWJ = 0x200D
    private const val VS16 = 0xFE0F
    private const val VS15 = 0xFE0E
    private const val TOUCHE = 0x20E3

    private fun indicateurRegional(c: Int) = c in 0x1F1E6..0x1F1FF
    private fun tonDePeau(c: Int) = c in 0x1F3FB..0x1F3FF
    private fun etiquette(c: Int) = c in 0xE0020..0xE007F

    /** Caractère pouvant commencer un émoji. Les symboles anciens (U+2665, U+2600) n'en sont qu'avec VS16 ou par usage. */
    private fun base(c: Int): Boolean = c in 0x1F000..0x1FAFF ||
        c in 0x2600..0x27BF ||
        c in 0x2300..0x23FF ||
        c in 0x2B05..0x2B55 ||
        c in 0x2190..0x21FF ||
        c == 0x00A9 || c == 0x00AE || c == 0x203C || c == 0x2049 || c == 0x2122 ||
        c == 0x2139 || c == 0x24C2 || c == 0x25AA || c == 0x25AB || c == 0x25B6 ||
        c == 0x25C0 || c in 0x25FB..0x25FE || c == 0x3030 || c == 0x303D ||
        c == 0x3297 || c == 0x3299

    private fun toucheNumerotee(c: Int) = c in '0'.code..'9'.code || c == '#'.code || c == '*'.code

    /**
     * Nombre d'émojis si [texte] n'est fait que d'émojis (espaces permis entre eux),
     * entre 1 et [MAX_EN_GRAND] ; sinon null. Un caractère d'une autre nature,
     * même un seul, rend le message ordinaire.
     */
    fun enGrand(texte: String): Int? = decouper(texte)?.size

    /**
     * Émojis de [texte], un par élément (une famille ou un drapeau compte pour un),
     * si le message n'est fait que de 1 à [MAX_EN_GRAND] émojis ; sinon null.
     */
    fun decouper(texte: String): List<String>? {
        val points = texte.trim().codePoints().toArray()
        if (points.isEmpty()) return null
        val emojis = ArrayList<String>(MAX_EN_GRAND)
        var i = 0
        while (i < points.size) {
            val c = points[i]
            if (Character.isWhitespace(c)) {
                i++
                continue
            }
            val fin = finEmoji(points, i) ?: return null
            if (emojis.size == MAX_EN_GRAND) return null
            emojis += String(points, i, fin - i)
            i = fin
        }
        return emojis.takeIf { it.isNotEmpty() }
    }

    /**
     * Noms possibles de l'animation Noto d'un émoji (points de code en hexadécimal
     * joints par « _ »). Le catalogue de Google nomme certains émojis avec le
     * sélecteur VS16 et d'autres sans : on essaie les deux, dans cet ordre.
     */
    fun codesNoto(emoji: String): List<String> {
        val points = emoji.codePoints().toArray()
        val complet = points.joinToString("_") { Integer.toHexString(it) }
        val sansVs16 = points.filter { it != VS16 }.joinToString("_") { Integer.toHexString(it) }
        return listOf(complet, sansVs16).filter { it.isNotEmpty() }.distinct()
    }

    /**
     * Famille d'un émoji, qui décide de son animation de repli : un cœur bat, une
     * main salue, une flamme vacille. Seul le premier point de code compte, ce
     * qui range un cœur coloré ou une main teintée avec leur forme de base.
     */
    fun famille(emoji: String): FamilleEmoji {
        val c = emoji.codePointAt(0)
        return when {
            // Le coeur brisé est rangé avec les larmes avant la plage des coeurs qui le contient.
            c in LARMES -> FamilleEmoji.LARMES
            c in COEURS || c in 0x1F493..0x1F49F || c in 0x1FA75..0x1FA77 -> FamilleEmoji.COEUR
            c in RIRES -> FamilleEmoji.RIRE
            c in COLERE -> FamilleEmoji.FEU
            c in MAINS || c in 0x1F446..0x1F44F || c in 0x1FAF0..0x1FAF8 -> FamilleEmoji.MAIN
            c in FETE -> FamilleEmoji.FETE
            c in 0x1F600..0x1F64F || c in 0x1F910..0x1F92F || c in 0x1F970..0x1F97F ||
                c in 0x1FAE0..0x1FAE8 || c == 0x1F9D0 || c == 0x263A -> FamilleEmoji.VISAGE
            c in 0x1F400..0x1F43F || c in 0x1F980..0x1F9AE || c == 0x1F54A -> FamilleEmoji.ANIMAL
            else -> FamilleEmoji.AUTRE
        }
    }

    private val COEURS = setOf(
        0x2764, 0x2763, 0x1F9E1, 0x1F90D, 0x1F90E, 0x1F5A4, 0x1F48C, 0x1F48B,
        0x1F60D, 0x1F618, 0x1F970, 0x1F63B, 0x1F498,
    )
    private val RIRES = setOf(0x1F602, 0x1F923, 0x1F606, 0x1F605, 0x1F604, 0x1F601, 0x1F639, 0x1F638)
    private val LARMES = setOf(
        0x1F622, 0x1F62D, 0x1F625, 0x1F61E, 0x1F614, 0x1F97A, 0x1F63F, 0x1F629, 0x1F62B, 0x1F613, 0x1F494,
    )
    private val COLERE = setOf(0x1F525, 0x1F4A5, 0x26A1, 0x1F4A2, 0x1F621, 0x1F620, 0x1F92C, 0x1F92F)
    private val MAINS = setOf(
        0x1F64C, 0x1F64F, 0x1F91D, 0x1F590, 0x270A, 0x270B, 0x270C, 0x1F918, 0x1F919, 0x1F91E,
        0x1F91F, 0x1F4AA, 0x261D, 0x1F596, 0x1F932,
    )
    private val FETE = setOf(
        0x1F389, 0x1F38A, 0x1F381, 0x1F382, 0x1F388, 0x1F973, 0x2728, 0x2B50, 0x1F31F, 0x1F4AB,
        0x1F386, 0x1F387, 0x1F3C6, 0x1F947, 0x1F680,
    )

    /** Indice qui suit l'émoji commençant en [debut], ou null si ce n'est pas un émoji. */
    private fun finEmoji(p: IntArray, debut: Int): Int? {
        val c = p[debut]
        // Touche numérotée : chiffre, VS16 facultatif, puis le cadre de touche.
        if (toucheNumerotee(c)) {
            var j = debut + 1
            if (j < p.size && p[j] == VS16) j++
            return if (j < p.size && p[j] == TOUCHE) j + 1 else null
        }
        // Drapeau : deux indicateurs régionaux.
        if (indicateurRegional(c)) {
            return if (debut + 1 < p.size && indicateurRegional(p[debut + 1])) debut + 2 else null
        }
        if (!base(c)) return null
        var j = debut + 1
        while (j < p.size) {
            val s = p[j]
            when {
                s == VS15 -> return null // présentation texte demandée explicitement
                s == VS16 || tonDePeau(s) || etiquette(s) -> j++
                // Séquence ZWJ (famille, métier) : le suivant fait partie du même émoji.
                s == ZWJ && j + 1 < p.size && base(p[j + 1]) -> j += 2
                else -> break
            }
        }
        return j
    }
}

/** Famille d'émoji : chacune a son animation de repli (voir PosesEmoji). */
enum class FamilleEmoji { COEUR, RIRE, LARMES, FEU, MAIN, FETE, VISAGE, ANIMAL, AUTRE }
