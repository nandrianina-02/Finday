package com.finday.app.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.finday.app.app
import com.finday.app.core.log.Journal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Avis de MMS (WAP push). Le téléchargement des MMS n'est pas encore dans
 * Finday : on prévient l'utilisateur, sans simuler de message (CDC 8, 22).
 */
class MmsWapPushReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val expediteur = runCatching { expediteur(intent.getByteArrayExtra("data")) }.getOrNull()
        Journal.event("mms-recu", "téléchargement non pris en charge")
        val enCours = goAsync()
        context.app.scope.launch(Dispatchers.IO) {
            try {
                context.app.messageNotifier.notifyMms(expediteur)
            } finally {
                enCours.finish()
            }
        }
    }

    /**
     * Lit le champ « From » (0x89) de l'avis m-notification-ind : longueur,
     * jeton « adresse présente » (0x80), puis la chaîne terminée par un zéro.
     * Lecture volontairement prudente : en cas de doute, pas d'expéditeur.
     */
    private fun expediteur(pdu: ByteArray?): String? {
        if (pdu == null) return null
        for (i in 0 until pdu.size - 3) {
            if (pdu[i] != 0x89.toByte()) continue
            val longueur = pdu[i + 1].toInt() and 0xFF
            if (longueur >= 31 || pdu[i + 2] != 0x80.toByte()) continue
            var j = i + 3
            val fin = minOf(pdu.size, i + 2 + longueur)
            // Une chaîne encodée peut commencer par une longueur et un jeu de caractères.
            while (j < fin && (pdu[j].toInt() and 0xFF) !in 0x20..0x7E) j++
            val sb = StringBuilder()
            while (j < fin && pdu[j].toInt() != 0) {
                sb.append((pdu[j].toInt() and 0xFF).toChar())
                j++
            }
            val adresse = sb.toString().substringBefore("/TYPE").trim()
            return adresse.takeIf { a -> a.isNotEmpty() && a.any { it.isLetterOrDigit() } }
        }
        return null
    }
}
