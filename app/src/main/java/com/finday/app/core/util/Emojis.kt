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
    fun enGrand(texte: String): Int? {
        val points = texte.trim().codePoints().toArray()
        if (points.isEmpty()) return null
        var i = 0
        var nombre = 0
        while (i < points.size) {
            val c = points[i]
            if (Character.isWhitespace(c)) {
                i++
                continue
            }
            val fin = finEmoji(points, i) ?: return null
            nombre++
            if (nombre > MAX_EN_GRAND) return null
            i = fin
        }
        return nombre.takeIf { it > 0 }
    }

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
