package com.finday.app.telecom

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.telecom.CallAudioState
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.finday.app.app
import com.finday.app.core.prefs.Settings
import com.finday.app.core.theme.FindayTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Écran d'appel (CDC 4 bis), au-dessus de l'écran verrouillé. Le retour
 * arrière ferme l'écran sans raccrocher : l'appel continue et reste
 * accessible par sa notification.
 */
class InCallActivity : ComponentActivity() {

    private var proximite: PowerManager.WakeLock? = null

    // Langue choisie dans Finday (CDC 15), appliquée avant toute ressource.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.finday.app.core.system.Language.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // L'écran d'appel est toujours sombre (forceDark) : sans style explicite, un téléphone en
        // thème clair dessinerait des icônes de barre système sombres sur ce fond sombre.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handle(intent)

        setContent {
            val s by app.prefs.settings.collectAsStateWithLifecycle(Settings())
            // Toujours sombre : lisible au soleil comme dans le noir, et
            // économe sur les écrans OLED pendant un long appel.
            FindayTheme(accent = s.accent, textScale = s.textScale, forceDark = true) {
                InCallScreen(onFinish = { if (!isFinishing) finish() })
            }
        }

        // Capteur de proximité : écran éteint contre l'oreille, seulement
        // quand le son sort par le combiné (CDC 4 bis).
        lifecycleScope.launch {
            combine(CallManager.calls, CallManager.audio) { calls, audio ->
                val p = CallManager.primary(calls)
                @Suppress("DEPRECATION")
                val surCombine = audio == null || audio.route == CallAudioState.ROUTE_EARPIECE
                p != null && (p.isActive || p.isDialing) && surCombine
            }.collect { actif -> setProximity(actif) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.action == ACTION_ANSWER) CallManager.answer()
    }

    /**
     * Touche de volume pendant la sonnerie d'un appel entrant (sans communication en cours) :
     * elle coupe la sonnerie sans refuser l'appel. En communication, elle règle le volume.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (com.finday.app.core.appel.CoupureVolume.estToucheVolume(keyCode) &&
            CallManager.ringing() != null && CallManager.primary() == null
        ) {
            CallManager.couperSonnerie?.invoke()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun setProximity(on: Boolean) {
        if (on) {
            if (proximite?.isHeld == true) return
            val pm = getSystemService(PowerManager::class.java) ?: return
            if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
            proximite = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "finday:proximite").apply {
                setReferenceCounted(false)
                acquire(4 * 60 * 60 * 1000L)
            }
        } else {
            proximite?.let { if (it.isHeld) it.release() }
            proximite = null
        }
    }

    override fun onDestroy() {
        setProximity(false)
        super.onDestroy()
    }

    companion object {
        const val ACTION_ANSWER = "com.finday.app.call.ANSWER"
    }
}
