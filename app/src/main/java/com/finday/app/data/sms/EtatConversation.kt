package com.finday.app.data.sms

/**
 * État d'échec d'une conversation dans la liste. La colonne « error » des fils Android
 * reste levée tant qu'un seul ancien message a échoué, même après des dizaines de messages
 * réussis : la liste affichait alors « Échec d'envoi » à la place du dernier message. Une
 * conversation n'est en échec que si son DERNIER message l'est. Partie pure, testée.
 */
object EtatConversation {
    /** Écart toléré entre la date du fil et celle du message échoué (les dates MMS sont à la seconde). */
    const val TOLERANCE_MS = 2_000L

    /**
     * [dateDernierMessage] : date du fil (celle de son message le plus récent).
     * [dateDernierEchec] : date du plus récent message échoué du fil, null s'il n'y en a pas.
     */
    fun enEchec(dateDernierMessage: Long, dateDernierEchec: Long?): Boolean =
        dateDernierEchec != null && dateDernierEchec + TOLERANCE_MS >= dateDernierMessage

    /**
     * Aperçu, date et échec d'une conversation SMS rencontrant un échange Internet :
     * c'est le message le plus récent des deux qui fait foi. Rend (apercu, date, enEchec).
     */
    fun dernier(
        apercuSms: String,
        dateSms: Long,
        echecSms: Boolean,
        apercuInternet: String,
        dateInternet: Long,
        echecInternet: Boolean,
    ): Triple<String, Long, Boolean> =
        if (dateInternet > dateSms) Triple(apercuInternet, dateInternet, echecInternet) else Triple(apercuSms, dateSms, echecSms)
}
