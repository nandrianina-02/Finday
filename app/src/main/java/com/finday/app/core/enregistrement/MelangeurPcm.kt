package com.finday.app.core.enregistrement

/** Fréquence commune du fichier : 16 kHz mono suffit à la voix et garde des fichiers légers. */
const val TAUX_CIBLE = 16_000

/** Deux secondes de retard au plus par source : au-delà, les plus anciens échantillons sont abandonnés. */
private const val CAPACITE = TAUX_CIBLE * 2

enum class SourcePcm { MICRO, RECU }

/**
 * Mélange de deux flux PCM 16 bits arrivant par des rappels distincts (le
 * micro de WebRTC et le son reçu), sur des fils différents et à des cadences
 * propres. Chaque flux est ramené en mono à [TAUX_CIBLE] par interpolation
 * linéaire, empilé, puis [extraire] rend la somme, un silence complétant le
 * flux qui n'a rien livré (micro coupé, correspondant muet).
 *
 * Sans dépendance à Android : testable sur la JVM.
 */
class MelangeurPcm {
    private val tampons = mapOf(SourcePcm.MICRO to Tampon(), SourcePcm.RECU to Tampon())

    /** Ajoute des échantillons entrelacés (`canaux` voix par trame) d'une source. */
    fun ajouter(source: SourcePcm, pcm: ShortArray, taux: Int, canaux: Int) {
        if (pcm.isEmpty() || taux <= 0 || canaux <= 0) return
        tampons.getValue(source).ajouter(pcm, taux, canaux)
    }

    /** Vrai dès qu'une source a livré au moins un échantillon. */
    fun aLivre(source: SourcePcm): Boolean = tampons.getValue(source).total > 0

    /** Rend [n] échantillons mélangés (somme bornée), en consommant les deux files. */
    fun extraire(n: Int): ShortArray {
        val a = tampons.getValue(SourcePcm.MICRO).prendre(n)
        val b = tampons.getValue(SourcePcm.RECU).prendre(n)
        return ShortArray(n) { i ->
            (a[i].toInt() + b[i].toInt()).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    private class Tampon {
        private val donnees = ShortArray(CAPACITE)
        private var debut = 0
        private var taille = 0

        /** Échantillons reçus depuis le début, tous passages confondus. */
        @Volatile
        var total = 0L
            private set

        // Position (en échantillons d'entrée, relative au début du bloc) du prochain échantillon de sortie, et
        // dernier échantillon du bloc précédent : l'interpolation ne fait pas de saut d'un bloc à l'autre.
        private var position = 0.0
        private var precedent = 0

        @Synchronized
        fun ajouter(pcm: ShortArray, taux: Int, canaux: Int) {
            val n = pcm.size / canaux
            if (n == 0) return
            val mono = IntArray(n) { i ->
                var somme = 0
                for (c in 0 until canaux) somme += pcm[i * canaux + c].toInt()
                somme / canaux
            }
            total += n
            if (taux == TAUX_CIBLE) {
                for (v in mono) empiler(v)
                return
            }
            val pas = taux.toDouble() / TAUX_CIBLE
            while (position < n - 1) {
                val i0 = Math.floor(position).toInt()
                val frac = position - i0
                val a = if (i0 < 0) precedent else mono[i0]
                val b = mono[i0 + 1]
                empiler((a + (b - a) * frac).toInt())
                position += pas
            }
            position -= n
            precedent = mono[n - 1]
        }

        private fun empiler(v: Int) {
            if (taille == CAPACITE) {
                // Plein : on perd le plus ancien plutôt que de faire grandir le retard.
                debut = (debut + 1) % CAPACITE
                taille--
            }
            donnees[(debut + taille) % CAPACITE] = v.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            taille++
        }

        @Synchronized
        fun prendre(n: Int): ShortArray {
            val sortie = ShortArray(n)
            val k = minOf(n, taille)
            for (i in 0 until k) sortie[i] = donnees[(debut + i) % CAPACITE]
            debut = (debut + k) % CAPACITE
            taille -= k
            return sortie
        }
    }
}
