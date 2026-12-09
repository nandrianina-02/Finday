package com.finday.app.core.sons

/** Les deux sons des discussions, livrés avec l'application (res/raw). */
enum class Son { ENVOI, RECEPTION }

/** Mode de sonnerie du téléphone, indépendant d'Android pour pouvoir se tester. */
enum class ModeSonnerie { NORMAL, VIBREUR, SILENCIEUX }

/** Le message le plus récent affiché dans une discussion ; [recu] vaut faux pour un message écrit sur ce téléphone. */
data class DernierMessage(val cle: String, val date: Long, val recu: Boolean)

/**
 * Quand jouer un son dans une discussion : la partie pure, sans Android. Un son est un confort,
 * jamais une gêne : il se tait dès que le téléphone est en vibreur ou en silencieux, en « Ne pas
 * déranger », pendant un appel, ou si l'utilisateur l'a coupé dans les réglages.
 */
object LogiqueSons {
    /** Après le premier affichage, les changements de la liste viennent du chargement (SMS puis Internet), pas d'un message arrivé. */
    const val DELAI_CHARGEMENT_MS = 1_500L

    fun peutJouer(reglage: Boolean, mode: ModeSonnerie, nePasDeranger: Boolean, enAppel: Boolean): Boolean =
        reglage && mode == ModeSonnerie.NORMAL && !nePasDeranger && !enAppel

    /**
     * Son à jouer quand la liste des messages d'une discussion ouverte change. Seul un message reçu,
     * plus récent que le dernier vu, dans une discussion visible, en fait entendre un : un message
     * écrit ici a son propre son, un message qui disparaît (suppression) n'en a aucun, et l'ouverture
     * de la discussion ou son chargement ne sonne jamais.
     *
     * @param precedent le dernier message vu, null avant le premier affichage
     * @param ecouleMs temps passé depuis le premier affichage
     */
    fun sonDeReception(precedent: DernierMessage?, courant: DernierMessage?, visible: Boolean, ecouleMs: Long): Son? {
        if (precedent == null || courant == null || !visible) return null
        if (ecouleMs < DELAI_CHARGEMENT_MS) return null
        if (courant.cle == precedent.cle || !courant.recu) return null
        return if (courant.date > precedent.date) Son.RECEPTION else null
    }
}
