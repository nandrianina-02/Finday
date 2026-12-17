package com.finday.app.telecom

import android.bluetooth.BluetoothDevice
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.DisconnectCause
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Photographie d'un appel Telecom, lisible par l'interface sans toucher à l'objet système. */
data class CallInfo(
    val call: Call,
    val id: Int,
    val state: Int,
    val number: String,
    /** Numéro masqué ou restreint par le réseau : jamais rappelable. */
    val isHidden: Boolean,
    val account: PhoneAccountHandle?,
    /** Début de la communication (horloge murale), 0 tant que l'appel n'est pas décroché. */
    val connectTime: Long,
    val isIncoming: Boolean,
    val isConference: Boolean,
    val canHold: Boolean,
    val canMerge: Boolean,
    val canSwap: Boolean,
    val canSeparate: Boolean,
    val children: List<CallInfo>,
) {
    val isRinging: Boolean get() = state == Call.STATE_RINGING
    val isActive: Boolean get() = state == Call.STATE_ACTIVE
    val isHolding: Boolean get() = state == Call.STATE_HOLDING
    val isDialing: Boolean
        get() = state == Call.STATE_DIALING || state == Call.STATE_CONNECTING ||
            state == Call.STATE_SELECT_PHONE_ACCOUNT || state == Call.STATE_NEW || state == Call.STATE_PULLING_CALL
    val isEnded: Boolean get() = state == Call.STATE_DISCONNECTED || state == Call.STATE_DISCONNECTING
}

/** Appel terminé, pour l'écran de résumé (CDC 4 bis : Rappeler, SMS, Ajouter aux contacts). */
data class EndedCall(
    val number: String,
    val isHidden: Boolean,
    val durationSeconds: Long,
    val missed: Boolean,
    val endedAt: Long,
)

/**
 * État des appels en cours, alimenté par [FindayInCallService]. Objet unique :
 * l'activité d'appel, les notifications et les actions des notifications
 * lisent la même source, sans dépendre du cycle de vie de l'activité.
 */
@Suppress("DEPRECATION")
object CallManager {

    private var service: InCallService? = null
    private val suivis = mutableListOf<Call>()
    /** Appels qui ont sonné : sert à savoir qu'un appel est entrant avant Android 10. */
    private val entrants = mutableSetOf<Int>()

    private val _calls = MutableStateFlow<List<CallInfo>>(emptyList())
    val calls: StateFlow<List<CallInfo>> = _calls

    private val _audio = MutableStateFlow<CallAudioState?>(null)
    val audio: StateFlow<CallAudioState?> = _audio

    private val _ended = MutableStateFlow<EndedCall?>(null)
    val ended: StateFlow<EndedCall?> = _ended

    /** Prévenu à chaque changement d'état d'un appel (sonnerie, notifications). */
    var onChanged: ((Call) -> Unit)? = null

    /**
     * Coupe la sonnerie de l'appel entrant sans le refuser (touche de volume sur l'écran
     * d'appel). Fourni par le service d'appel, qui joue la sonnerie ; null sans lui.
     */
    @Volatile
    var couperSonnerie: (() -> Unit)? = null

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) = changed(call)
        override fun onDetailsChanged(call: Call, details: Call.Details) = changed(call)
        override fun onChildrenChanged(call: Call, children: MutableList<Call>) = changed(call)
        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: MutableList<Call>) = changed(call)
        override fun onParentChanged(call: Call, parent: Call?) = changed(call)
    }

    private fun changed(call: Call) {
        if (stateOf(call) == Call.STATE_RINGING) entrants += System.identityHashCode(call)
        refresh()
        onChanged?.invoke(call)
    }

    fun attach(s: InCallService) {
        service = s
    }

    fun detach() {
        service = null
        suivis.toList().forEach { runCatching { it.unregisterCallback(callback) } }
        suivis.clear()
        refresh()
    }

    fun add(call: Call) {
        if (call in suivis) return
        suivis += call
        if (stateOf(call) == Call.STATE_RINGING) entrants += System.identityHashCode(call)
        call.registerCallback(callback)
        _ended.value = null
        refresh()
    }

    fun remove(call: Call) {
        val info = infoOf(call)
        runCatching { call.unregisterCallback(callback) }
        suivis.remove(call)
        entrants.remove(info.id)
        // Seuls les appels de premier niveau donnent un résumé : un participant
        // qui quitte une conférence ne clôt pas l'appel.
        if (call.parent == null) {
            val cause = call.details?.disconnectCause?.code
            _ended.value = EndedCall(
                number = info.number,
                isHidden = info.isHidden,
                durationSeconds = if (info.connectTime > 0) (System.currentTimeMillis() - info.connectTime) / 1000 else 0,
                missed = cause == DisconnectCause.MISSED,
                endedAt = System.currentTimeMillis(),
            )
        }
        refresh()
    }

    fun setAudioState(state: CallAudioState?) {
        _audio.value = state
    }

    fun refresh() {
        _calls.value = suivis.filter { it.parent == null && !infoOf(it).isEnded }.map { infoOf(it) }
    }

    fun stateOf(call: Call): Int =
        if (Build.VERSION.SDK_INT >= 31) call.details.state else call.state

    private fun infoOf(call: Call): CallInfo {
        val d = call.details
        val handle = d?.handle
        val presentation = d?.handlePresentation ?: TelecomManager.PRESENTATION_ALLOWED
        val number = handle?.schemeSpecificPart.orEmpty()
        val id = System.identityHashCode(call)
        val incoming = if (Build.VERSION.SDK_INT >= 29 && d != null) {
            d.callDirection == Call.Details.DIRECTION_INCOMING
        } else {
            id in entrants
        }
        return CallInfo(
            call = call,
            id = id,
            state = stateOf(call),
            number = number,
            isHidden = presentation != TelecomManager.PRESENTATION_ALLOWED || number.isBlank(),
            account = d?.accountHandle,
            connectTime = d?.connectTimeMillis ?: 0L,
            isIncoming = incoming,
            isConference = d?.hasProperty(Call.Details.PROPERTY_CONFERENCE) == true,
            canHold = d?.can(Call.Details.CAPABILITY_HOLD) == true || d?.can(Call.Details.CAPABILITY_SUPPORT_HOLD) == true,
            canMerge = d?.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) == true || call.conferenceableCalls.isNotEmpty(),
            canSwap = d?.can(Call.Details.CAPABILITY_SWAP_CONFERENCE) == true,
            canSeparate = d?.can(Call.Details.CAPABILITY_SEPARATE_FROM_CONFERENCE) == true,
            children = call.children.map { infoOf(it) },
        )
    }

    // --- Raccourcis d'interface ---

    /** Appel qui sonne en ce moment, s'il y en a un. */
    fun ringing(): CallInfo? = _calls.value.firstOrNull { it.isRinging }

    /** Appel au premier plan : en cours, sinon en numérotation, sinon en attente. */
    fun primary(list: List<CallInfo> = _calls.value): CallInfo? =
        list.firstOrNull { it.isActive } ?: list.firstOrNull { it.isDialing } ?: list.firstOrNull { it.isHolding }

    // --- Actions (CDC 4 bis) ---

    fun answer(info: CallInfo? = ringing()) {
        info?.call?.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    fun reject(info: CallInfo? = ringing()) {
        info?.call?.reject(false, null)
    }

    /** Rejet avec SMS rapide : Android l'envoie par l'application SMS par défaut. */
    fun rejectWithMessage(info: CallInfo?, text: String) {
        info?.call?.reject(true, text)
    }

    fun hangup(info: CallInfo? = primary() ?: ringing()) {
        val call = info?.call ?: return
        if (stateOf(call) == Call.STATE_RINGING) call.reject(false, null) else call.disconnect()
    }

    fun hangupAll() = _calls.value.forEach { hangup(it) }

    fun toggleHold(info: CallInfo?) {
        val call = info?.call ?: return
        if (stateOf(call) == Call.STATE_HOLDING) call.unhold() else call.hold()
    }

    fun setMuted(muted: Boolean) {
        service?.setMuted(muted)
    }

    fun setRoute(route: Int) {
        service?.setAudioRoute(route)
    }

    fun requestBluetooth(device: BluetoothDevice) {
        if (Build.VERSION.SDK_INT >= 28) service?.requestBluetoothAudio(device) else service?.setAudioRoute(CallAudioState.ROUTE_BLUETOOTH)
    }

    fun playDtmf(info: CallInfo?, c: Char) {
        info?.call?.playDtmfTone(c)
    }

    fun stopDtmf(info: CallInfo?) {
        info?.call?.stopDtmfTone()
    }

    /** Fusion en conférence : avec l'autre appel si Telecom le propose, sinon par l'opérateur. */
    fun merge(info: CallInfo?) {
        val call = info?.call ?: return
        val autre = call.conferenceableCalls.firstOrNull()
        if (autre != null) call.conference(autre) else call.mergeConference()
    }

    /** Bascule entre deux appels : celui en cours passe en attente, l'autre reprend. */
    fun swap() {
        val list = _calls.value
        val conf = list.firstOrNull { it.isConference && it.canSwap }
        if (conf != null) {
            conf.call.swapConference()
            return
        }
        val actif = list.firstOrNull { it.isActive }
        val attente = list.firstOrNull { it.isHolding }
        if (attente != null) {
            if (actif != null) actif.call.hold()
            attente.call.unhold()
        }
    }

    fun separate(child: CallInfo) {
        child.call.splitFromConference()
    }
}
