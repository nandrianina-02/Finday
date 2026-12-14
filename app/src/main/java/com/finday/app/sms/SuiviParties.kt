package com.finday.app.sms

/**
 * Suivi des parties d'un SMS long (CDC 7, 9). Android rend compte de chaque
 * partie séparément, dans un ordre qui n'est pas garanti : le message n'est
 * « envoyé » que si toutes ses parties l'ont été, et un échec reste acquis même
 * si une partie suivante réussit. L'état est écrit sur disque par
 * [SmsStatusReceiver] : le processus peut mourir entre deux parties.
 *
 * Logique pure, sans Android, pour être testée sur la JVM.
 */
object SuiviParties {

    /** Où en est un envoi : [essai] distingue un nouvel essai des retours tardifs du précédent. */
    data class Etat(val essai: Long, val total: Int, val echec: Boolean, val reussies: Set<Int>) {
        fun encoder(): String = "$essai;$total;${if (echec) 1 else 0};${reussies.sorted().joinToString(",")}"
    }

    enum class Decision { MARQUER_ENVOYE, MARQUER_ECHOUE, RIEN }

    /** Nouvel état à garder (null : plus rien à suivre) et action à mener sur le message. */
    data class Resultat(val etat: Etat?, val decision: Decision)

    fun decoder(texte: String?): Etat? {
        val champs = texte?.split(';') ?: return null
        if (champs.size != 4) return null
        val essai = champs[0].toLongOrNull() ?: return null
        val total = champs[1].toIntOrNull() ?: return null
        val reussies = champs[3].split(',').mapNotNull { it.toIntOrNull() }.toSet()
        return Etat(essai, total, champs[2] == "1", reussies)
    }

    fun appliquer(actuel: Etat?, essai: Long, partie: Int, total: Int, reussie: Boolean): Resultat {
        // Retour d'un essai plus ancien arrivé après un nouvel essai : il ne dit rien du message actuel.
        if (actuel != null && essai < actuel.essai) return Resultat(actuel, Decision.RIEN)
        val base = if (actuel == null || essai > actuel.essai) Etat(essai, total.coerceAtLeast(1), false, emptySet()) else actuel
        if (!reussie) {
            // Un seul marquage et un seul avis d'échec, quel que soit le nombre de parties perdues.
            return Resultat(base.copy(echec = true), if (base.echec) Decision.RIEN else Decision.MARQUER_ECHOUE)
        }
        val suite = base.copy(reussies = base.reussies + partie)
        return when {
            suite.echec -> Resultat(suite, Decision.RIEN)
            suite.reussies.size >= suite.total -> Resultat(null, Decision.MARQUER_ENVOYE)
            else -> Resultat(suite, Decision.RIEN)
        }
    }
}
