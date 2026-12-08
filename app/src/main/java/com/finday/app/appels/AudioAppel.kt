package com.finday.app.appels

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Mode audio d'un appel Internet : MODE_IN_COMMUNICATION règle l'annulation
 * d'écho et le routage comme pour un appel de téléphone. L'état précédent est
 * rendu à la fin pour ne pas laisser le téléphone en mode communication.
 *
 * Les sorties (écouteur, haut-parleur, casque filaire, Bluetooth) passent par
 * l'appareil de communication depuis Android 12, par le haut-parleur et la
 * liaison Bluetooth SCO avant. Quand l'appel est déclaré à Core-Telecom, c'est
 * lui qui choisit la sortie ([TelecomAppel]) et ce chemin n'est pas utilisé.
 */
class AudioAppel(contexte: Context) {
    private val audio = contexte.applicationContext.getSystemService(AudioManager::class.java)
    private var modeAvant = AudioManager.MODE_NORMAL
    private var focus: AudioFocusRequest? = null
    private var actif = false
    private var scoDemande = false
    private var surChangement: (() -> Unit)? = null

    private val retour = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(ajoutes: Array<out AudioDeviceInfo>?) { surChangement?.invoke() }
        override fun onAudioDevicesRemoved(retires: Array<out AudioDeviceInfo>?) { surChangement?.invoke() }
    }

    /** [onChangement] est prévenu quand un casque, un Bluetooth ou un câble apparaît ou disparaît. */
    fun commencer(onChangement: () -> Unit = {}) {
        if (actif || audio == null) return
        actif = true
        modeAvant = audio.mode
        val demande = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener { }
            .build()
        focus = demande
        audio.requestAudioFocus(demande)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        surChangement = onChangement
        runCatching { audio.registerAudioDeviceCallback(retour, Handler(Looper.getMainLooper())) }
    }

    /** Remet le mode communication (reprise après un appel téléphonique, qui l'a changé). */
    fun reprendre() {
        val a = audio ?: return
        if (!actif) return
        a.mode = AudioManager.MODE_IN_COMMUNICATION
        focus?.let { a.requestAudioFocus(it) }
    }

    /** Sorties utilisables maintenant. Le haut-parleur est toujours proposé. */
    @Suppress("DEPRECATION")
    fun disponibles(): Set<TypeSortie> {
        val a = audio ?: return setOf(TypeSortie.HAUT_PARLEUR)
        val appareils: List<AudioDeviceInfo> = if (Build.VERSION.SDK_INT >= 31) {
            a.availableCommunicationDevices
        } else {
            a.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }
        val out = mutableSetOf(TypeSortie.HAUT_PARLEUR)
        for (d in appareils) typeDe(d)?.let { out += it }
        return out
    }

    /** Applique une sortie. Faux si elle n'est plus disponible. */
    @Suppress("DEPRECATION")
    fun choisir(sortie: TypeSortie): Boolean {
        val a = audio ?: return false
        if (Build.VERSION.SDK_INT >= 31) {
            val appareil = a.availableCommunicationDevices.firstOrNull { typeDe(it) == sortie }
            if (appareil == null) {
                // Pas d'écouteur (tablette) ou sortie disparue : le système choisit.
                a.clearCommunicationDevice()
                return sortie == TypeSortie.HAUT_PARLEUR
            }
            return a.setCommunicationDevice(appareil)
        }
        if (sortie == TypeSortie.BLUETOOTH) {
            a.isSpeakerphoneOn = false
            if (!scoDemande) {
                scoDemande = true
                a.startBluetoothSco()
            }
            a.isBluetoothScoOn = true
        } else {
            if (scoDemande) {
                scoDemande = false
                a.isBluetoothScoOn = false
                a.stopBluetoothSco()
            }
            // Casque filaire et écouteur : le système route seul dès que le haut-parleur est éteint.
            a.isSpeakerphoneOn = sortie == TypeSortie.HAUT_PARLEUR
        }
        return true
    }

    @Suppress("DEPRECATION")
    fun terminer() {
        val a = audio ?: return
        if (!actif) return
        actif = false
        runCatching { a.unregisterAudioDeviceCallback(retour) }
        surChangement = null
        if (Build.VERSION.SDK_INT >= 31) {
            a.clearCommunicationDevice()
        } else {
            a.isSpeakerphoneOn = false
            if (scoDemande) {
                scoDemande = false
                a.isBluetoothScoOn = false
                a.stopBluetoothSco()
            }
        }
        a.mode = modeAvant
        focus?.let { a.abandonAudioFocusRequest(it) }
        focus = null
    }

    private fun typeDe(d: AudioDeviceInfo): TypeSortie? = when (d.type) {
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> TypeSortie.ECOUTEUR
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> TypeSortie.HAUT_PARLEUR
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET -> TypeSortie.CASQUE_FILAIRE
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> TypeSortie.BLUETOOTH
        // BLE Audio : constante apparue en API 31, donc lue seulement à partir de là.
        else -> if (Build.VERSION.SDK_INT >= 31 && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET) TypeSortie.BLUETOOTH else null
    }
}
