package com.finday.app.core.security

/**
 * Décisions du verrouillage de Finday (CDC 17), sans Android pour les tester.
 *
 * L'état « verrouillé » ne peut pas vivre seulement dans l'activité : une rotation, le
 * multi-fenêtre ou un changement de thème la recréent, et une activité restaurée après la
 * mort du processus (réouverture depuis les applications récentes) repartirait déverrouillée.
 * Il vit donc à deux endroits : l'état sauvegardé de l'activité, et une session propre au
 * processus, qui disparaît avec lui.
 */
object Verrouillage {

    /**
     * Verrouiller à la création de l'activité ?
     *
     * @param active réglage « verrouiller Finday »
     * @param nouvelleActivite aucune instance précédente à restaurer : ouverture ordinaire
     * @param etaitVerrouillee état sauvegardé par l'instance précédente
     * @param sessionOuverte Finday déverrouillée dans ce processus et pas reverrouillée depuis ;
     *   faux dans un processus neuf, même si l'activité est restaurée
     */
    fun aLaCreation(active: Boolean, nouvelleActivite: Boolean, etaitVerrouillee: Boolean, sessionOuverte: Boolean): Boolean =
        etaitVerrouillee || (active && (nouvelleActivite || !sessionOuverte))

    /**
     * Verrouiller au retour au premier plan ? [departMs] vaut 0 tant que Finday n'est pas
     * passée en arrière-plan depuis le dernier retour.
     */
    fun auRetour(active: Boolean, departMs: Long, maintenantMs: Long, delaiSecondes: Int): Boolean =
        active && departMs > 0 && maintenantMs - departMs > delaiSecondes * 1000L
}
