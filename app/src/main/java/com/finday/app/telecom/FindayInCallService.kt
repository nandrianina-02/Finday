package com.finday.app.telecom

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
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
import com.finday.app.core.appel.CoupureVolume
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

    private companion object {
        /** Au-delà, l'appel sonne : mieux vaut un appel indésirable qu'un appel attendu perdu. */
        const val DELAI_DECISION = 2_000L
    }

    /** Appels refusés d'office : ils ne passent ni par l'écran ni par le résumé de fin. */
    private val refuses = mutableSetOf<Int>()

    /** Appels entrants dont la décision de blocage n'est pas encore prise (fil principal seulement). */
    private val enExamen = mutableSetOf<Int>()

    /** Appel dont la sonnerie a été coupée par une touche de volume : elle ne doit pas repartir au changement suivant. */
    private var sonnerieCoupeePour: Int? = null

    private val coupure by lazy { CoupureVolume(this) { couperSonnerie(depuisTouche = true) } }

    override fun onCreate() {
        super.onCreate()
        CallManager.attach(this)
        CallManager.onChanged = { update() }
        CallManager.couperSonnerie = { couperSonnerie(depuisTouche = true) }
        portee.launch { app.prefs.settings.collect { reglages = it } }
    }

    override fun onDestroy() {
        portee.cancel()
        stopRinging()
        CallManager.onChanged = null
        CallManager.couperSonnerie = null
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
        val id = System.identityHashCode(call)
        enExamen += id
        // Le fil principal n'est jamais bloqué : quand réglages, blocages et
        // répertoire sont déjà en mémoire, la coroutine (Main.immediate) décide
        // sans se suspendre, donc avant toute sonnerie. Au démarrage à froid, elle
        // attend leur lecture, bornée par DELAI_DECISION, puis laisse sonner.
        portee.launch {
            val motif = withTimeoutOrNull(DELAI_DECISION) { motifDeRefus(call) }
            // Appel raccroché par l'appelant pendant l'examen : plus rien à montrer.
            if (!enExamen.remove(id)) return@launch
            if (motif != null) {
                refuses += id
                runCatching { call.reject(false, null) }
                Journal.event("appel", "refusé d'office")
                app.callNotifier.notifyRefused(motif)
                return@launch
            }
            accueillir(call)
        }
    }

    private fun accueillir(call: Call) {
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
        val id = System.identityHashCode(call)
        // Terminé avant la fin de l'examen : jamais ajouté, rien à retirer.
        if (enExamen.remove(id)) return
        if (refuses.remove(id)) return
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
    private suspend fun motifDeRefus(call: Call): String? {
        if (CallManager.stateOf(call) != Call.STATE_RINGING) return null
        val d = call.details ?: return null
        val numero = d.handle?.schemeSpecificPart.orEmpty()
        val masque = d.handlePresentation != TelecomManager.PRESENTATION_ALLOWED || numero.isBlank()
        if (!masque && estUrgence(numero)) return null
        val s = reglages ?: withContext(Dispatchers.IO) { app.prefs.current() }
        return when {
            masque -> if (s.blockHiddenCalls) getString(R.string.common_private_number) else null
            app.blocks.estBloqueParFinday(numero) -> PhoneNumbers.pretty(numero)
            // Sans accès au répertoire (estConnu null), on ne sait pas qui est inconnu : on laisse sonner.
            s.blockUnknownCalls -> if (estInconnu(numero)) PhoneNumbers.pretty(numero) else null
            else -> null
        }
    }

    /**
     * L'index en mémoire suffit quand il connaît le numéro ; sinon on interroge
     * le répertoire directement : au démarrage à froid l'index peut être vide ou
     * avoir été lu avant le premier déverrouillage, ce qui faisait laisser
     * sonner tous les inconnus.
     */
    private suspend fun estInconnu(numero: String): Boolean {
        if (app.contacts.index.value.find(numero) != null) return false
        return app.contacts.estConnu(numero) == false
    }

    private fun estUrgence(numero: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 29) {
            getSystemService(TelephonyManager::class.java)?.isEmergencyNumber(numero) == true
        } else {
            @Suppress("DEPRECATION")
            PhoneNumberUtils.isEmergencyNumber(numero)
        }
    }.getOrDefault(true)

    /**
     * Android le demande quand il intercepte lui-même une touche de volume pendant que le
     * téléphone sonne (Android 10 et plus). Finday jouant sa propre sonnerie, c'est à lui
     * de l'arrêter ; l'appel continue de sonner à l'écran et peut être pris.
     */
    override fun onSilenceRinger() {
        couperSonnerie(depuisTouche = false)
        // Un appel Internet qui sonne au même moment se tait aussi (sans effet s'il n'y en a pas).
        app.appels.couperSonnerie()
    }

    /**
     * Arrête sonnerie et vibration de l'appel entrant, sans le refuser. [depuisTouche] : la
     * demande vient de Finday (écran d'appel, session de volume) ; on prévient aussi Telecom,
     * au cas où une sonnerie du système jouerait en plus de la nôtre.
     */
    @android.annotation.SuppressLint("MissingPermission")
    private fun couperSonnerie(depuisTouche: Boolean) {
        val r = CallManager.ringing() ?: return
        sonnerieCoupeePour = r.id
        stopRinging()
        if (depuisTouche) {
            runCatching { getSystemService(TelecomManager::class.java)?.silenceRinger() }
        }
        Journal.event("appel", "sonnerie coupée")
    }

    /** Sonnerie et notifications suivent l'état de l'ensemble des appels. */
    private fun update() {
        val notifier = app.callNotifier
        val index = app.contacts.index.value
        val ringing = CallManager.ringing()
        val primary = CallManager.primary()
        if (ringing == null || ringing.id != sonnerieCoupeePour) sonnerieCoupeePour = null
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
        // Déjà en cours, sonnerie ou vibration seule : update() est rappelé à chaque changement de
        // détail de l'appel. Tester seulement « en lecture » relançait la vibration à chaque fois en
        // mode vibreur, et pouvait créer une seconde sonnerie qu'aucun arrêt ne retrouvait.
        if (sonnerie != null || vibreur != null || boucle != null) return
        if (info.id == sonnerieCoupeePour) return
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
        // Une touche de volume coupera ce qui va sonner ou vibrer.
        coupure.armer()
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
        coupure.liberer()
        boucle?.let { handler.removeCallbacks(it) }
        boucle = null
        runCatching { sonnerie?.stop() }
        sonnerie = null
        runCatching { vibreur?.cancel() }
        vibreur = null
    }
}
