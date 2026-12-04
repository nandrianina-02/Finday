package com.finday.app.data.recharge

import com.finday.app.core.util.Operator

/** Parts de pixels rouges et jaunes très saturés dans une image (0 à 1). */
data class ColorShares(val red: Float, val yellow: Float)

/**
 * Couleur de marque d'une carte de recharge (rouge Airtel, jaune Yas), pour
 * reconnaître l'opérateur quand le texte n'en dit rien : la carte Yas ne porte
 * aucun nom. Calcul pur sur des pixels ARGB, testé hors appareil.
 *
 * Seuls les pixels très saturés et assez clairs comptent : le bois, la peau ou
 * une table de fond sont ternes et ne doivent pas passer pour du jaune.
 */
object CardColors {

    private const val SATURATION_MIN = 0.6f
    private const val VALEUR_MIN = 0.5f

    fun shares(pixels: IntArray): ColorShares {
        if (pixels.isEmpty()) return ColorShares(0f, 0f)
        var rouge = 0
        var jaune = 0
        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            if (max == 0) continue
            val valeur = max / 255f
            val saturation = (max - min).toFloat() / max
            if (saturation < SATURATION_MIN || valeur < VALEUR_MIN) continue
            val ecart = (max - min).toFloat()
            val teinte = when (max) {
                r -> 60f * (((g - b) / ecart) % 6f)
                g -> 60f * ((b - r) / ecart + 2f)
                else -> 60f * ((r - g) / ecart + 4f)
            }.let { if (it < 0f) it + 360f else it }
            when {
                teinte < 12f || teinte >= 348f -> rouge++
                teinte in 38f..65f -> jaune++
            }
        }
        val n = pixels.size.toFloat()
        return ColorShares(rouge / n, jaune / n)
    }

    fun brandOf(pixels: IntArray): Operator? {
        val s = shares(pixels)
        return RechargeCode.brandOfColors(s.red, s.yellow)
    }
}
