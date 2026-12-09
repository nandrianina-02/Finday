package com.finday.app.telecom

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import com.finday.app.core.prefs.Settings as Reglages
import com.finday.app.R
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.telephony.PhoneNumberUtils
import com.finday.app.core.util.PhoneNumbers
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import com.finday.app.app
import com.finday.app.core.log.Journal

/**
 * Service d'appel d'Android (CDC 4 bis, 18). Actif seulement quand Finday est
 * l'application Téléphone par défaut ; il fournit alors l'interface d'appel,
 * la sonnerie (IN_CALL_SERVICE_RINGING) et les notifications.
 */
class FindayInCallService : InCallService() {

    private val handler = Handler(Looper.getMainLooper())
    private var sonnerie: Ringtone? = null
    private var vibreur: Vibrator? = null
    private var boucle: Runnable? = null
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Réglages de blocage gardés en mémoire : la décision se prend avant la sonnerie. */
    private var reglages: Reglages? = null

    /** Appels refusés d'office : ils ne passent ni par l'écran ni par le résumé de fin. */
    private val refuses = mutableSetOf<Int>()

    override fun onCreate() {
        super.onCreate()
        CallManager.attach(this)
        CallManager.onChanged = { update() }
        portee.launch { app.prefs.settings.collect { reglages = it } }
    }

    override fun onDestroy() {
        portee.cancel()
        stopRinging()
        CallManager.onChanged = null
        CallManager.detach()
        app.callNotifier.cancelCall()
        super.onDestroy()
    }

    /**
     * Un appel Internet de Finday est déclaré à Android comme appel autogéré
     * (Core-Telecom) : Android ne le montre normalement pas à ce service, mais si
     * un appareil le fait, il reste hors de l'écran d'appel téléphonique, qui est
     * celui des appels GSM. L'écran d'un appel Internet est `AppelActivity`.
     */
    private fun autogere(call: Call): Boolean =
        Build.VERSION.SDK_INT >= 29 && call.details?.hasProperty(Call.Details.PROPERTY_SELF_MANAGED) == true

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        if (autogere(call)) return
        motifDeRefus(call)?.let { motif ->
            refuses += System.identityHashCode(call)
            runCatching { call.reject(false, null) }
            Journal.event("appel", "refusé d'office")
            app.callNotifier.notifyRefused(motif)
            return
        }
        CallManager.add(call)
        Journal.event("appel", "ajout")
        update()
        // Appel sortant : l'écran d'appel s'ouvre directement (le service lié
        // par le système peut lancer une activité depuis l'arrière-plan). Un
        // appel entrant passe par l'intention plein écran de la notification :
        // plein écran si le téléphone est verrouillé, bandeau s'il est utilisé.
        if (CallManager.stateOf(call) != Call.STATE_RINGING) {
            runCatching {
                startActivity(Intent(this, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        if (autogere(call)) return
        if (refuses.remove(System.identityHashCode(call))) return
        CallManager.remove(call)
        Journal.event("appel", "fin")
        update()
        // Le système écrit l'appel dans le journal juste après : le widget
        // (appels manqués) est mis à jour avec un léger délai (CDC 19).
        com.finday.app.widget.FindayWidget.refresh(this, 2_000)
        // Le journal d'appels vient de changer : le travail rapide attend de lui-même que le système l'ait écrit.
        com.finday.app.sync.MoteurSync.declencher(this)
    }

    @Deprecated("Remplacé par onCallEndpointChanged en API 34, encore appelé.")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        @Suppress("DEPRECATION")
        super.onCallAudioStateChanged(audioState)
        CallManager.setAudioState(audioState)
    }

    /**
     * Blocage avancé (CDC 5) : numéro masqué, numéro absent du répertoire,
     * numéro ou préfixe bloqué par Finday. Retourne le libellé à afficher dans
     * l'avis de refus, ou null pour laisser sonner. Un numéro d'urgence n'est
     * jamais refusé, et un appel sortant jamais concerné.
     */
    private fun motifDeRefus(call: Call): String? {
        if (CallManager.stateOf(call) != Call.STATE_RINGING) return null
        val d = call.details ?: return null
        val numero = d.handle?.schemeSpecificPart.orEmpty()
        val masque = d.handlePresentation != TelecomManager.PRESENTATION_ALLOWED || numero.isBlank()
        if (!masque && estUrgence(numero)) return null
        val s = reglages ?: runBlocking { withTimeoutOrNull(300) { app.prefs.current() } } ?: Reglages()
        return when {
            masque -> if (s.blockHiddenCalls) getString(R.string.common_private_number) else null
            app.blocks.isBlockedLocally(numero) -> PhoneNumbers.pretty(numero)
            s.blockUnknownCalls -> {
                val index = app.contacts.index.value
                // Sans accès au répertoire, on ne sait pas qui est inconnu : on laisse sonner.
                if (!index.isEmpty && index.find(numero) == null) PhoneNumbers.pretty(numero) else null
            }
            else -> null
        }
    }

    private fun estUrgence(numero: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 29) {
            getSystemService(TelephonyManager::class.java)?.isEmergencyNumber(numero) == true
        } else {
            @Suppress("DEPRECATION")
            PhoneNumberUtils.isEmergencyNumber(numero)
        }
    }.getOrDefault(true)

    /** Sonnerie et notifications suivent l'état de l'ensemble des appels. */
    private fun update() {
        val notifier = app.callNotifier
        val index = app.contacts.index.value
        val ringing = CallManager.ringing()
        val primary = CallManager.primary()
        if (ringing != null && primary == null) {
            startRinging(ringing)
            notifier.notifyIncoming(ringing, index.find(ringing.number)?.name)
        } else {
            stopRinging()
            when {
                primary != null -> notifier.notifyOngoing(primary, index.find(primary.number)?.name)
                // Appel en attente pendant une communication : la tonalité d'appel
                // en attente est jouée par le réseau, on garde la notification.
                ringing != null -> notifier.notifyIncoming(ringing, index.find(ringing.number)?.name)
                else -> notifier.cancelCall()
            }
        }
    }

    /**
     * Respect du mode du téléphone et de « Ne pas déranger » (CDC 4 bis) :
     * silencieux = rien, vibreur = vibration seule. En mode prioritaire, seuls
     * les favoris sonnent ; la règle exacte d'Android n'est pas lisible par
     * une application, c'est l'approximation retenue.
     */
    private fun startRinging(info: CallInfo) {
        if (sonnerie?.isPlaying == true || boucle != null) return
        val audio = getSystemService(AudioManager::class.java) ?: return
        val nm = getSystemService(NotificationManager::class.java)
        val filtre = nm?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
        val favori = app.contacts.index.value.find(info.number)?.starred == true
        val dndBloque = when (filtre) {
            NotificationManager.INTERRUPTION_FILTER_NONE, NotificationManager.INTERRUPTION_FILTER_ALARMS -> true
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> !favori
            else -> false
        }
        if (dndBloque) return
        val mode = audio.ringerMode
        if (mode == AudioManager.RINGER_MODE_SILENT) return
        val vibrerAussi = mode == AudioManager.RINGER_MODE_VIBRATE ||
            Settings.System.getInt(contentResolver, "vibrate_when_ringing", 0) == 1
        if (vibrerAussi) startVibration()
        if (mode == AudioManager.RINGER_MODE_NORMAL) {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val r = runCatching { RingtoneManager.getRingtone(this, uri) }.getOrNull() ?: return
            r.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            if (Build.VERSION.SDK_INT >= 28) r.isLooping = true
            runCatching { r.play() }
            sonnerie = r
            if (Build.VERSION.SDK_INT < 28) {
                // Pas de lecture en boucle avant Android 9 : on relance à la fin.
                val tache = object : Runnable {
                    override fun run() {
                        val s = sonnerie ?: return
                        if (!s.isPlaying) runCatching { s.play() }
                        handler.postDelayed(this, 1000)
                    }
                }
                boucle = tache
                handler.postDelayed(tache, 1000)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun startVibration() {
        val v = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            getSystemService(Vibrator::class.java)
        } ?: return
        if (!v.hasVibrator()) return
        val attributs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
        runCatching { v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 900, 900), 0), attributs) }
        vibreur = v
    }

    private fun stopRinging() {
        boucle?.let { handler.removeCallbacks(it) }
        boucle = null
        runCatching { sonnerie?.stop() }
        sonnerie = null
        runCatching { vibreur?.cancel() }
        vibreur = null
    }
}
