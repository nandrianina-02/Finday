package com.finday.app.appels

/** États d'un appel Internet, du point de vue de cet appareil. */
enum class EtatAppel {
    /** Offre envoyée, l'autre téléphone n'a pas encore répondu. */
    SORTANT,
    /** L'autre téléphone sonne. */
    SONNE,
    /** Offre reçue, la personne n'a pas encore décidé. */
    ENTRANT,
    /** Voix établie. */
    EN_COURS,
    TERMINE,
    REFUSE,
    OCCUPE,
    /** Aucun téléphone du correspondant n'a signalé qu'il sonnait : éteint, hors connexion. */
    INJOIGNABLE,
    ECHEC;

    val termine: Boolean get() = this == TERMINE || this == REFUSE || this == OCCUPE || this == INJOIGNABLE || this == ECHEC
}

/** Ce qui peut arriver à un appel : décision locale, message du correspondant, événement du moteur. */
enum class EvenementAppel {
    /** Le correspondant signale qu'il sonne. */
    SONNERIE_DISTANTE,
    /** Le média est établi des deux côtés. */
    MEDIA_ETABLI,
    REFUS_DISTANT,
    OCCUPE_DISTANT,
    /** Fin demandée par le correspondant (raccroché ou appel annulé avant réponse). */
    FIN_DISTANTE,
    /** Cette personne raccroche, ou annule son appel avant réponse. */
    RACCROCHER,
    /** Cette personne refuse l'appel entrant. */
    REFUSER,
    /** Aucune réponse dans le délai de 45 s. */
    DELAI_ABSENCE,
    /** Appel sortant : aucun téléphone du correspondant n'a sonné dans le délai (DELAI_INJOIGNABLE_MS). */
    INJOIGNABLE,
    /** Signalisation ou connexion impossible. */
    ECHEC,
    /** Un autre appareil du même compte a répondu ou refusé : celui-ci cesse de sonner (lot 3). */
    REPONDU_AILLEURS,
}

/**
 * Machine à états de l'appel, sans dépendance à Android : les transitions
 * se testent sans téléphone. Un appel terminé ne change plus ; un événement
 * qui n'a pas de sens dans l'état courant est ignoré plutôt que de corrompre
 * l'appel (les messages arrivent dans le désordre ou en double).
 */
fun transition(etat: EtatAppel, evenement: EvenementAppel): EtatAppel {
    if (etat.termine) return etat
    val sortant = etat == EtatAppel.SORTANT || etat == EtatAppel.SONNE
    return when (evenement) {
        EvenementAppel.SONNERIE_DISTANTE -> if (etat == EtatAppel.SORTANT) EtatAppel.SONNE else etat
        EvenementAppel.MEDIA_ETABLI -> if (etat == EtatAppel.EN_COURS) etat else EtatAppel.EN_COURS
        EvenementAppel.REFUS_DISTANT -> if (sortant) EtatAppel.REFUSE else etat
        EvenementAppel.OCCUPE_DISTANT -> if (sortant) EtatAppel.OCCUPE else etat
        EvenementAppel.FIN_DISTANTE, EvenementAppel.RACCROCHER, EvenementAppel.DELAI_ABSENCE -> EtatAppel.TERMINE
        EvenementAppel.REFUSER -> if (etat == EtatAppel.ENTRANT) EtatAppel.REFUSE else EtatAppel.TERMINE
        EvenementAppel.ECHEC -> EtatAppel.ECHEC
        // Seulement tant que rien n'a sonné : un téléphone qui sonne attend la réponse jusqu'à 45 s.
        EvenementAppel.INJOIGNABLE -> if (etat == EtatAppel.SORTANT) EtatAppel.INJOIGNABLE else etat
        EvenementAppel.REPONDU_AILLEURS -> if (etat == EtatAppel.ENTRANT) EtatAppel.TERMINE else etat
    }
}

/** Faux dès que l'état est terminé : la ligne est libre pour un nouvel appel. */
fun EtatAppel.occupe(): Boolean = !termine

/** Message à envoyer au correspondant quand cette personne met fin à l'appel dans cet état. */
fun phaseDeFin(etat: EtatAppel): PhaseAppel? = when (etat) {
    EtatAppel.SORTANT, EtatAppel.SONNE -> PhaseAppel.ANNULE
    EtatAppel.ENTRANT -> PhaseAppel.REFUS
    EtatAppel.EN_COURS -> PhaseAppel.FIN
    else -> null
}
