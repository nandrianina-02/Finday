package com.finday.app.sms

import android.content.Context
import com.finday.app.app
import com.finday.app.core.util.PhoneNumbers
import com.finday.app.data.block.BlockRepository

/**
 * Filtres appliqués à un SMS reçu, une fois rangé dans la base du système
 * (CDC 6) : expéditeur bloqué rangé en spam, inconnu rangé en spam si
 * l'utilisateur l'a demandé, mots du filtre anti-spam sans notification.
 *
 * Les SMS reçus avant le premier déverrouillage ([LockedReception]) doivent
 * passer par les mêmes règles que les autres une fois le téléphone déverrouillé.
 * Cette logique est recopiée de SmsDeliverReceiver, qui ne l'appelle pas
 * encore : toute modification doit être reportée dans les deux, jusqu'à ce que
 * SmsDeliverReceiver appelle [traiter] à son tour.
 */
object FiltrageReception {

    enum class Traitement {
        /** Conversation rangée dans les spams, sans notification. */
        SPAM,

        /** Ni spam ni notification : mots du filtre anti-spam. */
        SILENCE,
        NOTIFIER,
    }

    /**
     * Décision seule, sans Android, pour être testée sur la JVM. Les tests
     * coûteux (base, répertoire) ne sont faits que si la règle en a besoin, dans
     * l'ordre du chemin de réception normal.
     *
     * [inconnuEnSpam] : réglage actif et adresse d'une personne (ni service
     * alphanumérique, ni numéro court). [repertoireLisible] : sans lui, tout le
     * monde serait inconnu et tout irait en spam.
     */
    suspend fun decider(
        bloque: suspend () -> Boolean,
        inconnuEnSpam: Boolean,
        repertoireLisible: Boolean,
        estInconnu: suspend () -> Boolean,
        filtreMots: Boolean,
        correspondMots: suspend () -> Boolean,
    ): Traitement = when {
        bloque() -> Traitement.SPAM
        inconnuEnSpam && repertoireLisible && estInconnu() -> Traitement.SPAM
        filtreMots && estInconnu() && correspondMots() -> Traitement.SILENCE
        else -> Traitement.NOTIFIER
    }

    /** Décide pour un SMS reçu de [adresse] ; [corps] null si on ne l'a pas (le filtre de mots ne s'applique pas). */
    suspend fun decider(context: Context, adresse: String, corps: String?): Traitement {
        val c = context.app
        val reglages = c.prefs.current()
        return decider(
            bloque = { c.blocks.isBlocked(adresse) },
            inconnuEnSpam = reglages.unknownSmsToSpam && PhoneNumbers.isDialable(adresse) && !PhoneNumbers.isShortCode(adresse),
            repertoireLisible = c.contacts.canRead(),
            estInconnu = { c.contacts.lookup(adresse) == null },
            filtreMots = reglages.spamFilter,
            correspondMots = { BlockRepository.matchesSpam(corps, c.db.spamWords().all().map { it.word }) },
        )
    }

    /** Applique la décision : spam, silence, ou notification de la conversation [fil]. */
    suspend fun traiter(context: Context, fil: Long, adresse: String, corps: String?): Traitement {
        val t = decider(context, adresse, corps)
        val c = context.app
        when (t) {
            Traitement.SPAM -> if (fil > 0) c.sms.setSpam(listOf(fil), true)
            Traitement.SILENCE -> Unit
            Traitement.NOTIFIER -> c.messageNotifier.notifyIncoming(fil, adresse)
        }
        return t
    }
}
