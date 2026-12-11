package com.finday.app.core.util

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Animation de repli d'un émoji affiché en grand, quand son animation Noto
 * n'est pas disponible (hors connexion, ou émoji absent du catalogue de
 * Google). Chaque famille a son mouvement, joué pendant [DUREE] secondes : un
 * cœur bat, une main salue, une flamme vacille, des larmes s'affaissent.
 *
 * La pose est une fonction pure du temps : l'écran n'anime qu'une horloge, et
 * l'animation se teste sans appareil.
 */
object PosesEmoji {

    /** Durée d'une animation, en secondes : au moins trois, comme demandé pour le clin d'œil. */
    const val DUREE = 3f

    /** Déformation à appliquer à l'émoji. Les décalages sont en dp, l'angle en degrés. */
    data class Pose(
        val echelleX: Float = 1f,
        val echelleY: Float = 1f,
        val angle: Float = 0f,
        val decalageX: Float = 0f,
        val decalageY: Float = 0f,
        val opacite: Float = 1f,
        /** Pivot vertical (0 en haut, 1 en bas) : une main salue depuis le poignet. */
        val pivotY: Float = 0.5f,
    )

    val REPOS = Pose()

    /**
     * Pose de [famille] à l'instant [t] (secondes). [entree] ajoute l'arrivée de
     * l'émoji, qui grandit depuis un tiers de sa taille.
     */
    fun pose(famille: FamilleEmoji, t: Float, entree: Boolean = false): Pose {
        if (t <= 0f && !entree) return REPOS.copy(pivotY = pivot(famille))
        val temps = t.coerceIn(0f, DUREE)
        // L'enveloppe ramène tout au repos sur la dernière demi-seconde : pas de saut à la fin.
        val env = 1f - lisse(DUREE - 0.5f, DUREE, temps)
        val brute = mouvement(famille, temps)
        val p = Pose(
            echelleX = 1f + (brute.echelleX - 1f) * env,
            echelleY = 1f + (brute.echelleY - 1f) * env,
            angle = brute.angle * env,
            decalageX = brute.decalageX * env,
            decalageY = brute.decalageY * env,
            pivotY = pivot(famille),
        )
        if (!entree) return p
        val arrivee = lisse(0f, 0.3f, temps)
        val e = 0.3f + 0.7f * arrivee
        return p.copy(echelleX = p.echelleX * e, echelleY = p.echelleY * e, opacite = arrivee)
    }

    private fun pivot(famille: FamilleEmoji): Float = when (famille) {
        FamilleEmoji.MAIN, FamilleEmoji.FEU, FamilleEmoji.VISAGE, FamilleEmoji.ANIMAL, FamilleEmoji.AUTRE -> 0.85f
        else -> 0.5f
    }

    private fun onde(frequence: Float, t: Float, phase: Float = 0f): Float =
        sin(2f * PI.toFloat() * frequence * t + phase)

    private fun mouvement(famille: FamilleEmoji, t: Float): Pose = when (famille) {
        // Double battement par seconde : boum-boum, puis un temps de repos.
        FamilleEmoji.COEUR -> {
            val phase = t % 1f
            val battement = 0.22f * cloche(phase, 0.12f, 0.07f) + 0.15f * cloche(phase, 0.36f, 0.07f)
            Pose(echelleX = 1f + battement, echelleY = 1f + battement)
        }
        // Secousse rapide, le corps qui sautille de rire.
        FamilleEmoji.RIRE -> {
            val saut = abs(onde(2.5f, t))
            Pose(
                echelleX = 1f + 0.05f * saut,
                echelleY = 1f + 0.05f * saut,
                angle = 9f * onde(5f, t),
                decalageY = -4f * saut,
            )
        }
        // Affaissement lent puis remontée, avec un léger frisson.
        FamilleEmoji.LARMES -> {
            val chute = sin(PI.toFloat() * t / DUREE)
            Pose(
                echelleX = 1f + 0.04f * chute,
                echelleY = 1f - 0.07f * chute,
                angle = -6f * chute + 1.5f * onde(3f, t) * chute,
                decalageY = 6f * chute,
            )
        }
        // Vacillement irrégulier d'une flamme : deux fréquences qui ne s'accordent pas.
        FamilleEmoji.FEU -> {
            val v = 0.09f * onde(4.3f, t) + 0.04f * onde(7.1f, t, 1f)
            Pose(echelleX = 1f - v * 0.6f, echelleY = 1f + v, angle = 3f * onde(2.9f, t))
        }
        // Salut de la main, depuis le poignet.
        FamilleEmoji.MAIN -> Pose(
            echelleX = 1.04f,
            echelleY = 1.04f,
            angle = 18f * onde(1.6f, t),
        )
        // Éclat au départ qui s'apaise en scintillement.
        FamilleEmoji.FETE -> {
            val eclat = 0.28f * onde(3f, t) * exp(-1.1f * t) + 0.05f * onde(5f, t)
            Pose(echelleX = 1f + eclat, echelleY = 1f + eclat, angle = 8f * onde(1.5f, t))
        }
        // Trois petits sauts, en s'inclinant.
        FamilleEmoji.VISAGE -> {
            val saut = abs(sin(PI.toFloat() * t))
            val ecrase = 1f - saut
            Pose(
                echelleX = 1f + 0.06f * ecrase * ecrase * ecrase,
                echelleY = 1f - 0.06f * ecrase * ecrase * ecrase,
                angle = 5f * onde(1f, t),
                decalageY = -10f * saut * (1f - t / (DUREE + 1f)),
            )
        }
        // Trottinement d'un côté à l'autre.
        FamilleEmoji.ANIMAL -> Pose(
            angle = 6f * onde(2f, t),
            decalageX = 6f * onde(1f, t),
            decalageY = -5f * abs(onde(2f, t)),
        )
        // Saut puis balancement qui s'amortit.
        FamilleEmoji.AUTRE -> Pose(
            echelleX = 1f + 0.12f * exp(-2f * t) * abs(onde(1.5f, t)),
            echelleY = 1f + 0.12f * exp(-2f * t) * abs(onde(1.5f, t)),
            angle = 12f * onde(1.2f, t) * exp(-0.6f * t),
            decalageY = -8f * abs(sin(PI.toFloat() * 1.5f * t)) * exp(-0.5f * t),
        )
    }

    /** Bosse centrée sur [centre], de demi-largeur [largeur] (gaussienne). */
    private fun cloche(x: Float, centre: Float, largeur: Float): Float {
        val u = (x - centre) / largeur
        return exp(-u * u)
    }

    /** Passage doux de 0 à 1 entre [a] et [b]. */
    private fun lisse(a: Float, b: Float, x: Float): Float {
        val u = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return u * u * (3f - 2f * u)
    }
}
