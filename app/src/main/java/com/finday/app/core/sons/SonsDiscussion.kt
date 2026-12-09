package com.finday.app.core.sons

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import com.finday.app.R
import com.finday.app.core.prefs.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Sons courts des discussions : un à l'envoi d'un message, un autre à l'arrivée d'un message dans la
 * discussion ouverte (là où aucune notification ne s'affiche). Joués par SoundPool sur le flux des
 * notifications, donc soumis au volume des notifications ; en plus, rien ne sonne en vibreur, en
 * silencieux, en « Ne pas déranger » ni pendant un appel ([LogiqueSons.peutJouer]).
 */
class SonsDiscussion(private val context: Context, prefs: Preferences, scope: CoroutineScope) {
    @Volatile
    private var actif = true

    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    private val pool: SoundPool by lazy {
        SoundPool.Builder()
            .setMaxStreams(2)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
    }
    private val identifiants = ConcurrentHashMap<Son, Int>()
    private val prets: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    init {
        scope.launch { prefs.settings.map { it.sonsDiscussion }.distinctUntilChanged().collect { actif = it } }
    }

    /** Charge les deux sons une seule fois ; un premier appel suffit, un son pas encore chargé est simplement omis. */
    @Synchronized
    fun precharger() {
        if (identifiants.isNotEmpty()) return
        pool.setOnLoadCompleteListener { _, id, statut -> if (statut == 0) prets.add(id) }
        identifiants[Son.ENVOI] = pool.load(context, R.raw.son_envoi, 1)
        identifiants[Son.RECEPTION] = pool.load(context, R.raw.son_reception, 1)
    }

    fun jouer(son: Son) {
        if (!actif || !autorise()) return
        precharger()
        val id = identifiants[son]?.takeIf { it in prets } ?: return
        runCatching { pool.play(id, VOLUME, VOLUME, 1, 0, 1f) }
    }

    private fun autorise(): Boolean {
        val mode = when (audio?.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> ModeSonnerie.NORMAL
            AudioManager.RINGER_MODE_VIBRATE -> ModeSonnerie.VIBREUR
            AudioManager.RINGER_MODE_SILENT -> ModeSonnerie.SILENCIEUX
            else -> ModeSonnerie.NORMAL
        }
        // « Ne pas déranger » : tout filtre autre que « tout autoriser » coupe le son (0 : inconnu, traité comme autorisé).
        val filtre = notifications?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
        val nePasDeranger = filtre != NotificationManager.INTERRUPTION_FILTER_ALL && filtre != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        // Appel de téléphone ou Internet en cours : le mode audio n'est plus « normal ».
        val enAppel = audio != null && audio.mode != AudioManager.MODE_NORMAL
        return LogiqueSons.peutJouer(true, mode, nePasDeranger, enAppel)
    }

    private companion object {
        /** Discret : bien en dessous de la sonnerie d'un message. */
        const val VOLUME = 0.55f
    }
}
