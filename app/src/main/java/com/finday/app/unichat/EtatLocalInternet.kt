package com.finday.app.unichat

/**
 * Épingle et archive des conversations Internet seules (compte sans fil SMS,
 * groupe). Ces états restent sur le téléphone : le serveur n'en sait rien, et
 * les SMS gardent les leurs dans la base de Finday. La clé est l'adresse
 * interne (AdresseInterne), stable même si le numéro d'un contact change.
 *
 * Logique pure, sans Android : elle se teste telle quelle.
 */
data class EtatLocalInternet(
    val epinglees: Set<String> = emptySet(),
    val archivees: Set<String> = emptySet(),
) {
    fun epingle(cle: String): Boolean = cle in epinglees

    fun archivee(cle: String): Boolean = cle in archivees

    fun epingler(cles: Collection<String>, epingler: Boolean): EtatLocalInternet =
        copy(epinglees = if (epingler) epinglees + cles else epinglees - cles.toSet())

    fun archiver(cles: Collection<String>, archiver: Boolean): EtatLocalInternet =
        copy(archivees = if (archiver) archivees + cles else archivees - cles.toSet())

    /** Une conversation vidée ne garde ni épingle ni archive : elle repart de zéro si un message arrive. */
    fun oublier(cles: Collection<String>): EtatLocalInternet =
        copy(epinglees = epinglees - cles.toSet(), archivees = archivees - cles.toSet())

    /**
     * Le geste « épingler » de la barre de sélection : si toutes les conversations
     * choisies le sont déjà, on les désépingle, sinon on épingle les autres.
     */
    fun toutesEpinglees(cles: Collection<String>): Boolean = cles.isNotEmpty() && cles.all { it in epinglees }
}
