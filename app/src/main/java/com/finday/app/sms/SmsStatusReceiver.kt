package com.finday.app.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony
import android.telephony.SmsMessage
import com.finday.app.app
import com.finday.app.core.log.Journal
import com.finday.app.sync.MoteurSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Retours d'envoi et de remise d'un SMS (CDC 7, 9). Un message découpé en
 * plusieurs parties est marqué échoué dès qu'une partie échoue, et envoyé
 * seulement quand toutes ses parties l'ont été ([SuiviParties]).
 */
class SmsStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val uri = intent.data ?: return
        val container = context.app
        val part = intent.getIntExtra(EXTRA_PART, 0)
        val total = intent.getIntExtra(EXTRA_TOTAL, 1)
        // Lu avant goAsync() : ensuite, le récepteur ne porte plus le résultat du broadcast.
        val code = resultCode
        // Les écritures dans le fournisseur SMS et le fichier des parties ne tiennent pas sur le fil
        // principal : sur un téléphone lent, une rafale de retours d'envoi gelait l'interface.
        val enCours = goAsync()
        container.scope.launch(Dispatchers.IO) {
            try {
                traiter(context, intent, uri, part, total, code)
                // Envoyé, échoué ou remis : le web montre cet état sous la bulle, il doit l'apprendre même Finday fermée.
                // L'état change sans que la date du fil bouge : la passe doit relire ce fil plutôt que le reprendre de mémoire.
                runCatching { MoteurSync.relireFil(container.sms.threadIdOf(uri)) }
                MoteurSync.declencher(context)
            } catch (e: Exception) {
                // SQLiteException, ou SecurityException si le rôle SMS a été retiré entre-temps.
                Journal.error("envoi-sms", e)
            } finally {
                enCours.finish()
            }
        }
    }

    private fun traiter(context: Context, intent: Intent, uri: Uri, part: Int, total: Int, code: Int) {
        val container = context.app
        when (intent.action) {
            ACTION_SENT -> {
                val reussie = code == Activity.RESULT_OK
                if (!reussie) Journal.event("envoi-sms", "échec code $code")
                val essai = intent.getLongExtra(EXTRA_ESSAI, 0L)
                when (suivre(context, uri.toString(), essai, part, total, reussie)) {
                    SuiviParties.Decision.MARQUER_ENVOYE -> container.sms.updateMessage(uri, ContentValues().apply {
                        put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT)
                    })
                    SuiviParties.Decision.MARQUER_ECHOUE -> {
                        container.smsSender.markFailed(uri, code)
                        container.messageNotifier.notifySendFailed(uri)
                    }
                    SuiviParties.Decision.RIEN -> Unit
                }
            }
            ACTION_DELIVERED -> {
                // Le statut est dans le PDU de rapport fourni par l'opérateur ;
                // sans PDU, on ne prétend rien (CDC 9).
                val pdu = intent.getByteArrayExtra("pdu") ?: return
                val format = intent.getStringExtra("format")
                val status = runCatching { SmsMessage.createFromPdu(pdu, format).status }.getOrNull() ?: return
                val valeur = when {
                    status == Telephony.Sms.STATUS_COMPLETE -> Telephony.Sms.STATUS_COMPLETE
                    status >= Telephony.Sms.STATUS_FAILED -> Telephony.Sms.STATUS_FAILED
                    status >= Telephony.Sms.STATUS_PENDING -> Telephony.Sms.STATUS_PENDING
                    else -> Telephony.Sms.STATUS_COMPLETE
                }
                if (part == total - 1 || valeur == Telephony.Sms.STATUS_FAILED) {
                    container.sms.updateMessage(uri, ContentValues().apply { put(Telephony.Sms.STATUS, valeur) })
                }
            }
        }
    }

    /**
     * État des parties gardé sur disque (écriture synchrone) : un échec sur la
     * première partie doit encore compter si le processus est tué avant le
     * retour de la dernière. On n'y garde que l'adresse interne du message
     * (« content://sms/… »), jamais son texte ni son destinataire (CDC 17).
     */
    private fun suivre(context: Context, cle: String, essai: Long, part: Int, total: Int, reussie: Boolean): SuiviParties.Decision =
        synchronized(VERROU) {
            val prefs = context.getSharedPreferences(FICHIER, Context.MODE_PRIVATE)
            val r = SuiviParties.appliquer(SuiviParties.decoder(prefs.getString(cle, null)), essai, part, total, reussie)
            val edition = prefs.edit()
            if (r.etat == null) edition.remove(cle) else edition.putString(cle, r.etat.encoder())
            // Les envois échoués ou jamais conclus ne s'accumulent pas indéfiniment.
            val limite = System.currentTimeMillis() - CONSERVATION
            prefs.all.forEach { (k, v) ->
                if (k != cle) {
                    val e = SuiviParties.decoder(v as? String)
                    if (e == null || e.essai < limite) edition.remove(k)
                }
            }
            edition.commit()
            r.decision
        }

    companion object {
        private const val FICHIER = "finday_envoi_parties"
        private const val CONSERVATION = 7 * 86_400_000L
        private val VERROU = Any()
        const val EXTRA_ESSAI = "essai"
        const val ACTION_SENT = "com.finday.app.SMS_SENT"
        const val ACTION_DELIVERED = "com.finday.app.SMS_DELIVERED"
        const val EXTRA_PART = "part"
        const val EXTRA_TOTAL = "total"
    }
}
