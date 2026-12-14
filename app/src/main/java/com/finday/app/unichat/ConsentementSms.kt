package com.finday.app.unichat

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.core.os.BundleCompat
import com.finday.app.core.log.Journal
import com.finday.app.core.system.Roles
import com.google.android.gms.auth.api.phone.SmsRetriever
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Code de vérification lu avec l'accord de la personne quand Finday n'est pas
 * l'application SMS par défaut. Google Play réserve READ_SMS à l'application
 * SMS par défaut : hors de ce rôle, Finday ne demande pas cette autorisation et
 * passe par l'API SMS User Consent des services Google Play. Android affiche
 * alors, à l'arrivée du SMS, une fenêtre qui montre ce seul message et demande
 * s'il peut être transmis à Finday ; rien d'autre de la boîte de réception
 * n'est lu.
 *
 * Le message accepté suit le même chemin que celui reçu par SmsDeliverReceiver
 * quand Finday est l'application SMS : [CodesVerification.signaler], qui ne
 * retient que les SMS du service et ne journalise jamais le code (CDC 17).
 *
 * La fenêtre de consentement doit être lancée par une activité :
 * [demande] la publie, et l'interface la lance dès qu'elle est visible
 * (ui/settings/LanceurConsentementSms.kt). Sans services Google Play (certains
 * téléphones), rien ne s'affiche : la saisie dans les cases reste possible.
 */
object ConsentementSms {

    private const val PAQUET_SERVICES_GOOGLE = "com.google.android.gms"

    private val _demande = MutableStateFlow<Intent?>(null)

    /** Fenêtre de consentement à lancer, ou null. */
    val demande: StateFlow<Intent?> = _demande.asStateFlow()

    private var recepteur: BroadcastReceiver? = null

    /** Durée d'écoute des services Google Play après un démarrage, un peu raccourcie par prudence. */
    private const val ECOUTE_MS = 4 * 60_000L

    @Volatile
    private var demarreLe = 0L

    /**
     * À appeler juste avant de demander un code : l'écoute ne voit que les SMS
     * arrivés après elle, pendant cinq minutes. Sans effet si Finday est
     * l'application SMS par défaut, qui reçoit elle-même le message.
     * [relancer] faux : rien n'est fait si une écoute est encore en cours, pour ne
     * pas la remplacer au moment où le SMS arrive.
     */
    fun demarrer(context: Context, relancer: Boolean = true) {
        if (Roles.isDefaultSms(context)) return
        val maintenant = System.currentTimeMillis()
        if (!relancer && maintenant - demarreLe < ECOUTE_MS) return
        demarreLe = maintenant
        val app = context.applicationContext
        ecouter(app)
        runCatching {
            SmsRetriever.getClient(app).startSmsUserConsent(null)
                .addOnFailureListener { e -> Journal.event("code_sms", "consentement indisponible : " + e.javaClass.simpleName) }
        }.onFailure { e -> Journal.event("code_sms", "consentement indisponible : " + e.javaClass.simpleName) }
    }

    /** La fenêtre publiée a été lancée : elle ne doit pas l'être une seconde fois. */
    fun lancee() {
        _demande.value = null
    }

    /** Réponse de la fenêtre : le SMS accepté est transmis comme un SMS reçu. */
    fun resultat(codeResultat: Int, donnees: Intent?) {
        if (codeResultat != Activity.RESULT_OK) {
            Journal.event("code_sms", "consentement refusé")
            return
        }
        val message = donnees?.getStringExtra(SmsRetriever.EXTRA_SMS_MESSAGE) ?: return
        CodesVerification.signaler(message)
    }

    @Synchronized
    private fun ecouter(app: Context) {
        if (recepteur != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != SmsRetriever.SMS_RETRIEVED_ACTION) return
                val extras = intent.extras ?: return
                val statut = BundleCompat.getParcelable(extras, SmsRetriever.EXTRA_STATUS, Status::class.java) ?: return
                if (statut.statusCode != CommonStatusCodes.SUCCESS) return
                val consentement = BundleCompat.getParcelable(extras, SmsRetriever.EXTRA_CONSENT_INTENT, Intent::class.java) ?: return
                if (sure(context, consentement)) _demande.value = consentement
            }
        }
        // Seuls les services Google Play détiennent SEND_PERMISSION : aucune autre application ne peut
        // publier une fausse fenêtre par ce récepteur, qui doit rester exporté pour les recevoir.
        ContextCompat.registerReceiver(
            app,
            r,
            IntentFilter(SmsRetriever.SMS_RETRIEVED_ACTION),
            SmsRetriever.SEND_PERMISSION,
            null,
            ContextCompat.RECEIVER_EXPORTED,
        )
        recepteur = r
    }

    /**
     * L'intention reçue sera lancée avec l'identité de Finday : elle doit viser les
     * services Google Play et ne donner accès à aucun fichier (redirection d'intention).
     */
    private fun sure(context: Context, intention: Intent): Boolean {
        val acces = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        if (intention.flags and acces != 0) return false
        val cible = intention.component?.packageName
            ?: intention.`package`
            ?: runCatching { intention.resolveActivity(context.packageManager)?.packageName }.getOrNull()
        return cible == PAQUET_SERVICES_GOOGLE
    }
}
