package com.finday.app.data.recharge

/**
 * Chronomètre d'un scan de carte : mesure sur le téléphone où le temps passe
 * (première image, lectures, opérateur). Ne retient que des durées en
 * millisecondes et le nom d'une étape : jamais un chiffre de la carte ni le
 * code lu (CDC 17). Le résumé part dans le journal local, exportable par
 * l'utilisateur, rien n'est envoyé.
 *
 * Les durées utiles pour juger la vitesse sont celles comptées depuis
 * l'instant où un code apparaît pour la première fois : avant, le temps dépend
 * surtout de l'utilisateur qui place la carte.
 */
class ScanTimer(private val horloge: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val debut = horloge()
    private var premiereImage = -1L
    private var codeVu = -1L
    private var confirme = -1L
    private var lectures = 0
    private var totalLectures = 0L
    private var plusLongue = 0L
    private var chemin = "aucun"
    private var dureeOperateur = 0L

    @Synchronized fun imageRecue() {
        if (premiereImage < 0) premiereImage = horloge() - debut
    }

    /** Durée d'une lecture des chiffres, quel qu'en soit le résultat. */
    @Synchronized fun lecture(ms: Long) {
        lectures++
        totalLectures += ms
        if (ms > plusLongue) plusLongue = ms
    }

    /** Première lecture qui ressemble à un code : la carte est en place. */
    @Synchronized fun codeVu() {
        if (codeVu < 0) codeVu = horloge() - debut
    }

    @Synchronized fun codeConfirme() {
        confirme = horloge() - debut
    }

    /** Étape qui a décidé de l'opérateur (couleur, texte en parallèle, texte direct, aucun) et sa durée. */
    @Synchronized fun operateur(etape: String, ms: Long) {
        chemin = etape
        dureeOperateur = ms
    }

    /** Une ligne pour le journal. [verifMs] : durée d'affichage du code avant l'envoi. */
    @Synchronized fun resume(verifMs: Long): String {
        val maintenant = horloge() - debut
        val moyenne = if (lectures > 0) totalLectures / lectures else 0L
        val depuisCode = if (codeVu >= 0) maintenant - codeVu else -1L
        val avantConfirmation = if (codeVu >= 0 && confirme >= 0) confirme - codeVu else -1L
        return "1re image=${premiereImage}ms, code vu a=${codeVu}ms, confirme apres=${avantConfirmation}ms " +
            "(lectures=$lectures moy=${moyenne}ms max=${plusLongue}ms), " +
            "operateur=$chemin ${dureeOperateur}ms, verification=${verifMs}ms, " +
            "envoi apres=${depuisCode}ms depuis le code vu"
    }
}
